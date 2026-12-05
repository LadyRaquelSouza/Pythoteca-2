package br.com.pythoteca.experimental.reader.assessment

import java.util.UUID

/** Observed availability intervals, not provider billing cycles or quota predictions.
 * Caller supplies a bounded observation snapshot from a single policy epoch.
 * No clock reads, probing, network, persistence or authority over routing.
 */
internal object AssessmentQuotaWindows {
    data class Window(
        val priorExhaustionAt: Long,
        val recoveredAt: Long,
        val exhaustedAgainAt: Long,
        val usage: AssessmentUsage.Summary,
        val estimatorVersions: Set<String>,
        val configurations: Set<String>
    ) {
        /** Counts only the observed active interval, excluding the terminal refusal.
         * Unknown token counts and uncertain request disposition remain visible.
         */
        val completeTokenObservation: Boolean get() =
            usage.input.unknownObservations == 0 && usage.output.unknownObservations == 0 &&
            usage.unknownDisposition == 0
    }

    data class Report(
        val windows: List<Window>,
        val leadingObservations: Int,
        val unavailableObservations: Int,
        val openObservations: Int,
        val ambiguousTimestamp: Boolean
    )

    /** Exact duplicate observations count once; conflict across scopes is rejected.
     * Equal timestamps within the chosen scope cannot establish causal order.
     * Leading data and the unfinished tail never become closed windows.
     */
    fun analyze(observations: List<AssessmentUsage.Observation>,
                scope: AssessmentUsage.QuotaScope): Report {
        require(observations.size <= 4096)
        val unique = LinkedHashMap<UUID, AssessmentUsage.Observation>()
        for (o in observations) {
            val previous = unique.putIfAbsent(o.identity.requestId, o)
            require(previous == null || previous == o) { "Conflicting request observation" }
        }
        val ordered = unique.values.filter { it.scope == scope }.sortedBy { it.observedAtMillis }
        if (ordered.zipWithNext().any { (a, b) -> a.observedAtMillis == b.observedAtMillis })
            return Report(emptyList(), 0, 0, 0, true)
        val windows = ArrayList<Window>()
        val active = ArrayList<AssessmentUsage.Observation>()
        var preceding: Long? = null
        var recovered: Long? = null
        var leading = 0
        var unavailable = 0
        for (o in ordered) {
            val exhausted = o.failure == AssessmentContract.Failure.QUOTA_EXHAUSTED
            val success = o.failure == null && o.disposition == AssessmentUsage.Disposition.ACCEPTED
            val previousExhaustion = preceding
            val recovery = recovered
            when {
                exhausted -> {
                    if (previousExhaustion != null && recovery != null) {
                        val versions = active.flatMap { listOfNotNull(it.input?.estimatorVersion,
                            it.output?.estimatorVersion) }.toSet()
                        val configurations = active.map { it.modelId + ":" + it.configurationId }.toSet()
                        windows.add(Window(previousExhaustion, recovery, o.observedAtMillis,
                            AssessmentUsage.summarize(active, scope), versions, configurations))
                    }
                    active.clear()
                    preceding = o.observedAtMillis
                    recovered = null
                    // Exhaustion itself is outside the active usage window.
                    unavailable++
                }
                previousExhaustion == null -> leading++
                recovery != null -> active.add(o)
                success -> {
                    recovered = o.observedAtMillis
                    active.add(o)
                }
                else -> unavailable++
            }
        }
        return Report(windows.toList(), leading, unavailable, active.size, false)
    }

    data class SampleStats(val samples: Int, val mean: Double, val minimum: Long,
                           val maximum: Long, val sampleStdDev: Double?)

    /** Descriptive request counts, not token quota or provider limits. */
    fun requestStats(windows: List<Window>): SampleStats? =
        stats(windows.map { it.usage.requests.toLong() })

    /** Token sample eligible only when all included observations have both counts,
     * no unknown disposition and no mixed estimation version. Reported and
     * estimated series are intentionally never pooled.
     */
    fun tokenStats(windows: List<Window>, origin: AssessmentUsage.Origin,
                   estimatorVersion: String? = null): SampleStats? {
        require((origin == AssessmentUsage.Origin.REPORTED && estimatorVersion == null) ||
            (origin == AssessmentUsage.Origin.ESTIMATED && !estimatorVersion.isNullOrBlank()))
        val values = windows.filter { w ->
            val u = w.usage
            w.completeTokenObservation && when (origin) {
                AssessmentUsage.Origin.REPORTED ->
                    u.input.estimatedObservations == 0 && u.output.estimatedObservations == 0
                AssessmentUsage.Origin.ESTIMATED ->
                    u.input.reportedObservations == 0 && u.output.reportedObservations == 0 &&
                    w.estimatorVersions == setOf(estimatorVersion)
            }
        }.map { w ->
            when (origin) {
                AssessmentUsage.Origin.REPORTED -> w.usage.input.reported + w.usage.output.reported
                AssessmentUsage.Origin.ESTIMATED -> w.usage.input.estimated + w.usage.output.estimated
            }
        }
        return stats(values)
    }

    private fun stats(values: List<Long>): SampleStats? {
        require(values.size <= 4096)
        if (values.isEmpty()) return null
        val mean = values.average()
        val deviation = if (values.size < 2) null else kotlin.math.sqrt(
            values.sumOf { val delta = it.toDouble() - mean; delta * delta } / (values.size - 1))
        return SampleStats(values.size, mean, values.minOrNull()!!, values.maxOrNull()!!, deviation)
    }
}
