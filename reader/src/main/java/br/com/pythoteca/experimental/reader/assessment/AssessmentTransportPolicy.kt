package br.com.pythoteca.experimental.reader.assessment

import java.io.InputStream
import java.util.Locale

/** H2e.1: offline transport boundary for synthetic fixtures only.
 * No socket, DNS, credential, real endpoint, adapter or authority to send.
 * A future provider must have its own reviewed envelope and endpoint policy;
 * generic HTTP status codes do not prove a provider's quota or billing state.
 */
internal object AssessmentTransportPolicy {
    const val FIXTURE_ENDPOINT = "https://assessment.invalid/v1/evaluate"
    const val METHOD = "POST"
    const val CONNECT_TIMEOUT_MS = 5_000
    const val TOTAL_TIMEOUT_MS = 30_000
    const val MAX_HEADERS = 32
    private const val MAX_HEADER_VALUE = 1024
    private const val MAX_HEADER_NAME = 64

    /** Deliberately exact allowlist; no redirects or URI normalization. */
    fun permitsEndpoint(url: String): Boolean = url == FIXTURE_ENDPOINT

    class Request private constructor(private val payload: ByteArray) {
        val endpoint: String get() = FIXTURE_ENDPOINT
        val method: String get() = METHOD
        val contentType: String get() = "application/json; charset=utf-8"
        val acceptEncoding: String get() = "identity"
        val followRedirects: Boolean get() = false
        fun body(): ByteArray = payload.copyOf()
        override fun toString() = "AssessmentTransportPolicy.Request(redacted)"
        companion object {
            fun fixture(academic: AssessmentContract.AcademicRequest): Request =
                Request(AssessmentWire.encodeRequest(academic))
        }
    }

    sealed interface ResponsePlan {
        data class Body(val length: Long?) : ResponsePlan
        data class Rejected(val failure: AssessmentContract.Failure) : ResponsePlan
    }

    /** Untrusted metadata already obtained by a bounded implementation.
     * This function limits what it processes; it cannot limit allocations by
     * the upstream client. Caller must close body, enforce TLS, deadlines,
     * header limits, no decompression and physical cancellation at transport.
     */
    fun planResponse(status: Int, headers: List<Pair<String, String>>): ResponsePlan {
        fun failure(reason: AssessmentContract.Failure) = ResponsePlan.Rejected(reason)
        val rejected = failure(AssessmentContract.Failure.SECURITY_REJECTED)
        val invalid = failure(AssessmentContract.Failure.INVALID_RESPONSE)
        if (status !in 100..599 || headers.size > MAX_HEADERS) return rejected
        val normalized = HashMap<String, String>()
        for ((name, value) in headers) {
            if (name.length !in 1..MAX_HEADER_NAME ||
                !name.matches(Regex("[A-Za-z0-9-]+")) ||
                value.length > MAX_HEADER_VALUE || value.any { it.code < 32 || it.code > 126 })
                return rejected
            val key = name.lowercase(Locale.ROOT)
            if (normalized.put(key, value) != null) return rejected
        }
        if (status in 300..399 || "location" in normalized) return rejected
        if (normalized["content-encoding"]?.lowercase(Locale.ROOT)?.let { it != "identity" } == true)
            return rejected
        // Do not accept an ambiguous framing representation in the fixture.
        // A reviewed provider adapter may support other transport framing.
        if ("transfer-encoding" in normalized) return rejected
        val length = normalized["content-length"]?.let {
            if (!it.matches(Regex("0|[1-9][0-9]{0,9}"))) return rejected
            it.toLongOrNull() ?: return rejected
        }
        // Never parse error bodies as academic output, nor infer exhausted
        // quota from a 429 or approved free use from a successful status.
        if (status != 200) return failure(when (status) {
            401, 403 -> AssessmentContract.Failure.INVALID_CREDENTIAL
            402 -> AssessmentContract.Failure.BILLING_UNKNOWN
            429 -> AssessmentContract.Failure.RATE_LIMITED
            408, 504 -> AssessmentContract.Failure.TIMEOUT
            else -> AssessmentContract.Failure.IO_FAILURE
        })
        val type = normalized["content-type"]?.lowercase(Locale.ROOT)
        if (type !in setOf("application/json", "application/json; charset=utf-8")) return invalid
        if (length != null && length !in 1L..AssessmentWire.MAX_RESPONSE_BYTES.toLong())
            return invalid
        return ResponsePlan.Body(length)
    }

    /** Original synchronous policy probe. The caller still owns [body]. */
    fun readResponse(status: Int, headers: List<Pair<String, String>>,
                     body: InputStream): AssessmentContract.Result =
        when (val plan = planResponse(status, headers)) {
            is ResponsePlan.Rejected -> AssessmentContract.Result.Technical(plan.failure)
            is ResponsePlan.Body -> AssessmentBody.result(AssessmentBody.read(body, plan.length))
        }
}
