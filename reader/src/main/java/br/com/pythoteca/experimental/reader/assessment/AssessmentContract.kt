package br.com.pythoteca.experimental.reader.assessment

/** H2a: pure, simulated contract. No credentials, IO, persistence or progress authority. */
internal object AssessmentContract {
    enum class Verdict { CORRECT, PARTIAL, INCORRECT, INCONCLUSIVE }
    enum class Failure { QUOTA_EXHAUSTED, RATE_LIMITED, UNAVAILABLE, INVALID_CREDENTIAL,
        BILLING_UNKNOWN, INVALID_RESPONSE, TIMEOUT, CANCELLED, SECURITY_REJECTED, IO_FAILURE }
    enum class Price { VERIFIED_FREE, PAID, UNKNOWN }
    enum class Availability { AVAILABLE, QUOTA_EXHAUSTED, COOLDOWN, UNKNOWN }
    enum class Mode { MIXED, CONTEXTUAL }
    data class AcademicRequest(val prompt: String, val criteria: String, val response: String,
        val context: String = "") {
        init {
            require(prompt.isNotBlank() && prompt.length <= 16384)
            require(criteria.isNotBlank() && criteria.length <= 16384)
            require(response.isNotBlank() && response.length <= 16384)
            require(context.length <= 16384)
        }
        // Do not accidentally expose academic payload through generated toString.
        override fun toString() = "AcademicRequest(redacted)"
    }
    data class Scope(val discipline: String, val mode: Mode) {
        init { require(discipline.matches(Regex("[a-z_]{1,64}"))) }
    }
    data class Model(val id: String, val provider: String, val configuration: String,
        val scope: Scope, val approved: Boolean, val consented: Boolean,
        val credentialReady: Boolean, val price: Price, val availability: Availability) {
        init {
            for (value in listOf(id, provider, configuration))
                require(value.matches(Regex("[A-Za-z0-9._:-]{1,128}")))
        }
    }
    sealed interface Result {
        data class Academic(val verdict: Verdict) : Result
        data class Technical(val failure: Failure) : Result
    }
    fun interface Adapter { fun evaluate(request: AcademicRequest): Result }

    /** Ordered snapshot, free-only, never retries a model in this simulated attempt. */
    fun select(models: List<Model>, scope: Scope, attempted: Set<String> = emptySet()): Model? {
        require(models.size <= 64 && models.map { it.id }.toSet().size == models.size)
        return models.firstOrNull { it.scope == scope && it.approved && it.consented &&
            it.credentialReady && it.price == Price.VERIFIED_FREE &&
            it.availability == Availability.AVAILABLE && it.id !in attempted }
    }
    fun mayAlternate(result: Result): Boolean = result is Result.Technical &&
        result.failure in setOf(Failure.QUOTA_EXHAUSTED, Failure.UNAVAILABLE)
    fun simulated(result: Result): Adapter = Adapter { result }
}
