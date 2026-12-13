package br.com.pythoteca.experimental.reader.assessment

import java.io.IOException
import java.io.InputStream

/** H2b.3: bounded local body reader. The caller owns and closes the source,
 * applies real transport deadlines/cancellation, and reads outside the route owner.
 * Length, when supplied, must describe the same decoded byte stream.
 * No network, decompression, headers or provider-specific interpretation here.
 */
internal object AssessmentBody {
    sealed interface ReadResult {
        /** Owns a bounded byte array; does not expose raw body or log it. */
        class Complete(private val bytes: ByteArray) : ReadResult {
            fun decode(): AssessmentContract.Result = AssessmentWire.decodeResponse(bytes)
            override fun toString() = "Complete(redacted)"
        }
        enum class Rejected : ReadResult { INVALID_BODY, IO_FAILURE }
    }

    /** Decode only after the route owner accepts the current ticket and time. */
    fun result(read: ReadResult): AssessmentContract.Result = when (read) {
        is ReadResult.Complete -> read.decode()
        ReadResult.Rejected.INVALID_BODY -> AssessmentContract.Result.Technical(
            AssessmentContract.Failure.INVALID_RESPONSE)
        ReadResult.Rejected.IO_FAILURE -> AssessmentContract.Result.Technical(
            AssessmentContract.Failure.IO_FAILURE)
    }

    /** At most the allowed bytes plus one overflow probe. No available(),
     * readBytes(), unbounded accumulation or retry on zero progress.
     * IOException is technical, not evidence of quota or eligibility to retry.
     */
    fun read(source: InputStream, declaredLength: Long? = null): ReadResult {
        val max = AssessmentWire.MAX_RESPONSE_BYTES
        if (declaredLength != null && declaredLength !in 1L..max.toLong())
            return ReadResult.Rejected.INVALID_BODY
        val capacity = declaredLength?.toInt() ?: max
        val buffer = ByteArray(capacity)
        var used = 0
        return try {
            while (used < capacity) {
                val remaining = capacity - used
                val count = source.read(buffer, used, remaining)
                if (count == -1) {
                    if (used == 0 || declaredLength != null) return ReadResult.Rejected.INVALID_BODY
                    return ReadResult.Complete(buffer.copyOf(used))
                }
                if (count <= 0 || count > remaining) return ReadResult.Rejected.INVALID_BODY
                used += count
            }
            // A full buffer is valid only if the very next read confirms EOF.
            if (source.read() != -1) return ReadResult.Rejected.INVALID_BODY
            ReadResult.Complete(buffer)
        } catch (_: IOException) {
            ReadResult.Rejected.IO_FAILURE
        }
    }
}
