package br.com.pythoteca.experimental.reader

/** Candidate runtime domain, independent of publication transport and UI.
 * Editorial v1 quiz -> SINGLE_CHOICE, text -> TEXT. Future formats need explicit decoding.
 */
internal object ReviewSession {
    enum class Format { SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE, TEXT, CODE }
    enum class Capability { PORTUGOL_STUDIO, JAVA8, JAVA8_SWING, PYTHON }
    enum class Purpose { RECOVERY, DIAGNOSTIC }
    data class Activity(
        val id: String,
        val modules: Set<String>,
        val disciplines: Set<String>,
        val primaryDiscipline: String,
        val family: String,
        val difficulty: Int,
        val format: Format,
        val capability: Capability? = null
    ) {
        init {
            require(id.matches(Regex("rev-[0-9]{4,12}")))
            require(modules.isNotEmpty() && modules.all { it.matches(Regex("aula[0-9]{2,8}")) })
            require(disciplines.isNotEmpty() && primaryDiscipline in disciplines)
            require(family.matches(Regex("[a-z0-9-]{1,128}")) && difficulty in 1..3)
            require((format == Format.CODE) == (capability != null))
        }
    }
    data class Request(
        val purpose: Purpose = Purpose.RECOVERY,
        val discipline: String? = null,
        val formats: Set<Format> = Format.entries.toSet(),
        val limit: Int = 6
    ) {
        init { require(limit in 1..50 && formats.isNotEmpty()) }
    }
    enum class RecommendationReason {
        NO_CONFIRMED_ANSWER, KNOWN_CONFIRMED_ANSWER_DATE, HISTORICAL_ERRORS,
        NO_KNOWN_ANSWER_DATE, DIAGNOSTIC_BASELINE
    }

    data class Recommendation(val activity: Activity, val reason: RecommendationReason)

    /** Recovery only: retain eligibility and variety, then prefer unanswered activities.
     * For answered activities, compare known session-completion dates from oldest to newest;
     * historical errors break ties only. An omission never resets practice recency.
     */
    fun recommend(
        bank: List<Activity>,
        availableModules: Set<String>,
        knownModules: Set<String>,
        request: Request,
        publicationRevision: String,
        evidence: ReviewEvidence.Snapshot,
        capabilities: Set<Capability> = emptySet()
    ): List<Recommendation> {
        require(publicationRevision.matches(Regex("[0-9a-f]{40}")))
        require(publicationRevision == evidence.publicationRevision)
        if (request.purpose == Purpose.DIAGNOSTIC) {
            return select(bank, availableModules, knownModules, request, capabilities)
                .map { Recommendation(it, RecommendationReason.DIAGNOSTIC_BASELINE) }
        }
        fun profile(activity: Activity) = evidence.profile(activity.id, request.purpose)
        val byEvidence = compareBy<Activity>(
            { a -> profile(a).let { if (it.confirmedAttempts == 0) 0 else if (it.lastAnsweredAt > 0) 1 else 2 } },
            { a -> profile(a).lastAnsweredAt },
            { a -> if (profile(a).historicalErrors > 0) 0 else 1 }
        )
        return selectOrdered(bank, availableModules, knownModules, request, capabilities, byEvidence)
            .map { activity ->
                val p = profile(activity)
                Recommendation(activity, when {
                    p.confirmedAttempts == 0 -> RecommendationReason.NO_CONFIRMED_ANSWER
                    p.lastAnsweredAt == 0L -> RecommendationReason.NO_KNOWN_ANSWER_DATE
                    p.historicalErrors > 0 -> RecommendationReason.HISTORICAL_ERRORS
                    else -> RecommendationReason.KNOWN_CONFIRMED_ANSWER_DATE
                })
            }
    }

    /** Known modules are explicit input; never infer intermediate lessons from position.
     * All prerequisites must belong to current authenticated catalog. Executable activities
     * require a validated capability; an empty set is the production-safe default.
     */
    fun select(
        bank: List<Activity>,
        availableModules: Set<String>,
        knownModules: Set<String>,
        request: Request,
        capabilities: Set<Capability> = emptySet()
    ): List<Activity> = selectOrdered(bank, availableModules, knownModules, request, capabilities)

    private fun selectOrdered(
        bank: List<Activity>,
        availableModules: Set<String>,
        knownModules: Set<String>,
        request: Request,
        capabilities: Set<Capability>,
        byEvidence: Comparator<Activity> = Comparator { _, _ -> 0 }
    ): List<Activity> {
        require(bank.map { it.id }.toSet().size == bank.size)
        val candidates = bank.filter {
            availableModules.containsAll(it.modules) &&
                (request.purpose == Purpose.DIAGNOSTIC || knownModules.containsAll(it.modules)) &&
                (request.discipline == null || it.primaryDiscipline == request.discipline) &&
                it.format in request.formats &&
                (it.capability == null || it.capability in capabilities)
        }.toMutableList()
        val selected = mutableListOf<Activity>()
        // Deterministic baseline: prefer unused families, then least represented format
        // and primary discipline. Evidence is optional and never overrides variety.
        while (candidates.isNotEmpty() && selected.size < request.limit) {
            val families = selected.map { it.family }.toSet()
            val next = candidates.minWithOrNull(compareBy<Activity>(
                { if (it.family in families) 1 else 0 },
                { a -> selected.count { it.format == a.format } },
                { a -> selected.count { it.primaryDiscipline == a.primaryDiscipline } }
            ).then(byEvidence).thenBy { it.id }) ?: break
            selected.add(next)
            candidates.remove(next)
        }
        return selected.toList()
    }
}
