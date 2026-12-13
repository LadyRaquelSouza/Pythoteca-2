package br.com.pythoteca.experimental.reader.assessment

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** H2e.2: injectable fixture only; deliberately not wired into ReviewWorker.
 * The owner settles its AssessmentExchange on a monotonic clock. It dispatches
 * run on an I/O lane; on successful cancellation/expiry it dispatches abort
 * on a different lane (one serial I/O queue cannot abort its own blocked read).
 * Nothing here authorizes network, retries, evidence or a provider.
 */
internal fun interface AssessmentOfflineTransport {
    /** Allocate an unopened handle, without I/O or blocking. */
    fun prepare(request: AssessmentTransportPolicy.Request): Handle

    interface Handle {
        /** One blocking response; publish a complete bounded metadata snapshot
         * (cap during acquisition, not after allocating an arbitrary response).
         */
        @Throws(IOException::class)
        fun response(): Envelope

        /** Safe concurrently with response/body acquisition and reading.
         * Must unblock them and remain effective if invoked before response().
         * No dependency on the I/O lane or the owner; does not close the
         * stream owned by the reader (unblock via the underlying operation).
         */
        @Throws(IOException::class)
        fun abort()
    }

    interface Envelope : Closeable {
        val status: Int
        val headers: List<Pair<String, String>>

        /** Lazily transfers ownership of the stream to the caller. Closing
         * the envelope must release any other owned resources, not reclose it.
         */
        @Throws(IOException::class)
        fun openBody(): InputStream
    }

    sealed interface Completion {
        data class Body(val read: AssessmentBody.ReadResult) : Completion
        data class Rejected(val failure: AssessmentContract.Failure) : Completion
        data object Aborted : Completion
    }

    class Call(transport: AssessmentOfflineTransport, request: AssessmentTransportPolicy.Request) {
        private val handle = transport.prepare(request)
        private val started = AtomicBoolean()
        private val aborted = AtomicBoolean()

        /** Call off the exchange owner. This never decodes the body; the
         * owner accepts the ticket and time before accessing the verdict.
         */
        fun run(): Completion {
            check(started.compareAndSet(false, true))
            if (aborted.get()) return Completion.Aborted
            val result = try {
                handle.response().use { response ->
                    if (aborted.get()) Completion.Aborted
                    else when (val plan =
                        AssessmentTransportPolicy.planResponse(response.status, response.headers)) {
                        is AssessmentTransportPolicy.ResponsePlan.Rejected ->
                            Completion.Rejected(plan.failure)
                        is AssessmentTransportPolicy.ResponsePlan.Body ->
                            if (aborted.get()) Completion.Aborted else response.openBody().use {
                                Completion.Body(AssessmentBody.read(it, plan.length))
                            }
                    }
                }
            } catch (_: IOException) {
                Completion.Rejected(AssessmentContract.Failure.IO_FAILURE)
            }
            return if (aborted.get()) Completion.Aborted else result
        }

        /** Return false for duplicate aborts. An I/O failure during abort is
         * not an exchange event and never overturns the owner's terminal state.
         */
        fun abort(): Boolean {
            if (!aborted.compareAndSet(false, true)) return false
            try {
                handle.abort()
            } catch (_: IOException) {
                // The fixture contract still requires unblocking outstanding I/O.
            }
            return true
        }
    }
}
