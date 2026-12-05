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

    enum class Round { FRESH, REPEAT, RETRY_ERRORS }
    data class ContinuingSelection(
        val recommendations: List<Recommendation>,
        val eligibleCount: Int,
        val unansweredCount: Int,
        val round: Round,
        val requested: Int
    ) {
        val exhausted: Boolean get() = recommendations.size < requested
    }

    /** Explicit round choice; never fill a fresh round with answered questions.
     * Seeded weighted draws within the best available diversity tier.
     * Stable ID order makes the draw independent of bank input order.
     */
    fun continuing(
        bank: List<Activity>, availableModules: Set<String>, knownModules: Set<String>,
        request: Request, publicationRevision: String, evidence: ReviewEvidence.Snapshot,
        seed: Long, round: Round = Round.FRESH, capabilities: Set<Capability> = emptySet()
    ): ContinuingSelection {
        require(request.purpose == Purpose.RECOVERY)
        require(publicationRevision.matches(Regex("[0-9a-f]{40}")) && publicationRevision == evidence.publicationRevision)
        val eligible = eligible(bank,availableModules,knownModules,request,capabilities)
        fun profile(a: Activity) = evidence.profile(a.id,request.purpose)
        val unanswered = eligible.count { profile(it).confirmedAttempts == 0 }
        val pool = eligible.filter {
            val p = profile(it)
            when (round) {
                Round.FRESH -> p.confirmedAttempts == 0
                Round.REPEAT -> p.confirmedAttempts > 0
                Round.RETRY_ERRORS -> p.historicalErrors > 0 && p.correct == 0
            }
        }.sortedBy { it.id }.toMutableList()
        val random = java.util.Random(seed)
        val selected = mutableListOf<Activity>()
        val result = mutableListOf<Recommendation>()
        // Ordinal recency rather than wall-clock subtraction; unknown stays unknown.
        val dates = pool.map { profile(it).lastAnsweredAt }.filter { it > 0 }.distinct().sorted()
        val ranks = dates.withIndex().associate { it.value to it.index }
        while (pool.isNotEmpty() && selected.size < request.limit) {
            val comparator = compareBy<Activity>(
                { a -> if (selected.any { it.family == a.family }) 1 else 0 },
                { a -> selected.count { it.format == a.format } },
                { a -> selected.count { it.primaryDiscipline == a.primaryDiscipline } })
            val best = pool.minWithOrNull(comparator) ?: break
            val tier = pool.filter { comparator.compare(it,best) == 0 }
            fun weight(a: Activity): Long {
                val p = profile(a)
                return if (round == Round.FRESH) {
                    if (p.presented == 0) 4L else 2L
                } else {
                    val rank = ranks[p.lastAnsweredAt]
                    val recency = if (rank == null) 1L else
                        1L + 3L * (dates.size - rank) / maxOf(1,dates.size)
                    recency + minOf(3,p.historicalErrors).toLong()
                }
            }
            val weights = tier.map { weight(it) }
            // At most 20k bank entries in the worker; bounded integer draw.
            var ticket = random.nextInt(weights.sum().toInt()).toLong()
            var chosen = tier.last()
            for (i in tier.indices) {
                ticket -= weights[i]
                if (ticket < 0) { chosen = tier[i]; break }
            }
            selected.add(chosen)
            pool.remove(chosen)
            val p = profile(chosen)
            result.add(Recommendation(chosen,when {
                p.confirmedAttempts == 0 -> RecommendationReason.NO_CONFIRMED_ANSWER
                p.lastAnsweredAt == 0L -> RecommendationReason.NO_KNOWN_ANSWER_DATE
                p.historicalErrors > 0 -> RecommendationReason.HISTORICAL_ERRORS
                else -> RecommendationReason.KNOWN_CONFIRMED_ANSWER_DATE
            }))
        }
        return ContinuingSelection(java.util.List.copyOf(result),eligible.size,unanswered,round,request.limit)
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
        val candidates = eligible(bank,availableModules,knownModules,request,capabilities).toMutableList()
        val selected = mutableListOf<Activity>()
        // Deterministic baseline retained for manual/diagnostic and regression oracles.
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

    private fun eligible(bank: List<Activity>, availableModules: Set<String>,
                         knownModules: Set<String>, request: Request,
                         capabilities: Set<Capability>): List<Activity> {
        require(bank.size <= 20000 && bank.map { it.id }.toSet().size == bank.size)
        return bank.filter {
            availableModules.containsAll(it.modules) &&
                (request.purpose == Purpose.DIAGNOSTIC || knownModules.containsAll(it.modules)) &&
                (request.discipline == null || it.primaryDiscipline == request.discipline) &&
                it.format in request.formats &&
                (it.capability == null || it.capability in capabilities)
        }
    }
}
