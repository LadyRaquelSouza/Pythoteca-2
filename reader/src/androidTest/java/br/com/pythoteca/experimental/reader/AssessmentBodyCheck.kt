package br.com.pythoteca.experimental.reader

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.UUID
import br.com.pythoteca.experimental.reader.assessment.AssessmentBody as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentExchange as E
import br.com.pythoteca.experimental.reader.assessment.AssessmentRoute as R
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U
import br.com.pythoteca.experimental.reader.assessment.AssessmentWire as W

internal object AssessmentBodyCheck {
    private class CountingSource(private val size: Int) : InputStream() {
        var consumed = 0
        var closed = false
        override fun read(): Int = if (consumed == size) -1 else {
            consumed++
            32
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (consumed == size) return -1
            val n = minOf(size - consumed, len, 137)
            b.fill(32.toByte(), off, off + n)
            consumed += n
            return n
        }
        override fun available(): Int = error("available must not be used")
        override fun close() { closed = true }
    }

    fun run() {
        val invalid = B.ReadResult.Rejected.INVALID_BODY
        val io = B.ReadResult.Rejected.IO_FAILURE
        val valid = """{"result":"correta"}""".toByteArray(Charsets.UTF_8)
        val correct = A.Result.Academic(A.Verdict.CORRECT)
        fun decode(body: B.ReadResult): A.Result = (body as B.ReadResult.Complete).decode()
        check(decode(B.read(ByteArrayInputStream(valid))) == correct)
        check(decode(B.read(ByteArrayInputStream(valid), valid.size.toLong())) == correct)
        val exact = valid + ByteArray(W.MAX_RESPONSE_BYTES - valid.size) { 32 }
        check(decode(B.read(ByteArrayInputStream(exact))) == correct)
        check(decode(B.read(ByteArrayInputStream(exact), exact.size.toLong())) == correct)
        check(B.read(ByteArrayInputStream(ByteArray(0))) == invalid)
        check(B.read(ByteArrayInputStream(valid), valid.size.toLong() + 1) == invalid)
        check(B.read(ByteArrayInputStream(valid), valid.size.toLong() - 1) == invalid)
        val huge = CountingSource(Int.MAX_VALUE)
        check(B.read(huge) == invalid)
        check(huge.consumed == W.MAX_RESPONSE_BYTES + 1 && !huge.closed)
        val shortDeclared = CountingSource(Int.MAX_VALUE)
        check(B.read(shortDeclared, 10) == invalid && shortDeclared.consumed == 11)
        for (length in listOf(-1L, 0L, W.MAX_RESPONSE_BYTES.toLong() + 1, Long.MAX_VALUE)) {
            val unread = CountingSource(Int.MAX_VALUE)
            check(B.read(unread, length) == invalid && unread.consumed == 0)
        }
        val zero = object : InputStream() {
            override fun read(): Int = error("unexpected probe")
            override fun read(b: ByteArray, off: Int, len: Int): Int = 0
        }
        check(B.read(zero) == invalid)
        val impossible = object : InputStream() {
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int = len + 1
        }
        check(B.read(impossible) == invalid)
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("synthetic")
        }
        check(B.read(broken) == io)
        val brokenProbe = object : ByteArrayInputStream(valid) {
            override fun read(): Int = throw SocketTimeoutException("synthetic")
        }
        check(B.read(brokenProbe, valid.size.toLong()) == io)
        val complete = B.read(ByteArrayInputStream(valid))
        check(complete.toString() == "Complete(redacted)")
        check(decode(B.read(ByteArrayInputStream(byteArrayOf(0xc0.toByte(), 0xaf.toByte())))) ==
            A.Result.Technical(A.Failure.INVALID_RESPONSE))

        val scope = A.Scope("java", A.Mode.CONTEXTUAL)
        val model = R.Candidate(A.Model("a", "synthetic", "v1", scope, true, true, true,
            A.Price.VERIFIED_FREE, A.Availability.AVAILABLE), U.QuotaScope("synthetic", UUID(0, 1), "a"))
        fun exchange() = E(R(UUID(0, 9), "a".repeat(64), 1, U.Purpose.RECOVERY, scope, 2, true), 100)
        val good = exchange()
        val a = good.issue(listOf(model), UUID(0, 10), 0)!!
        check(good.received(a.ticket, 99, complete) == E.Event.ACCEPTED && good.view().result == correct)
        check(good.received(a.ticket, 100, io) == E.Event.STALE)
        val oversized = exchange()
        val b = oversized.issue(listOf(model), UUID(0, 11), 0)!!
        check(oversized.received(b.ticket, 1, invalid) == E.Event.ACCEPTED)
        check(oversized.view().status == R.Status.PENDING &&
            oversized.view().result == A.Result.Technical(A.Failure.INVALID_RESPONSE))
        val failed = exchange()
        val c = failed.issue(listOf(model), UUID(0, 12), 0)!!
        check(failed.received(c.ticket, 1, io) == E.Event.ACCEPTED)
        check(failed.view().status == R.Status.PENDING &&
            failed.view().result == A.Result.Technical(A.Failure.IO_FAILURE))
        val late = exchange()
        val d = late.issue(listOf(model), UUID(0, 13), 0)!!
        check(late.received(d.ticket, 100, complete) == E.Event.TIMED_OUT)
        check(late.view().result == A.Result.Technical(A.Failure.TIMEOUT))
        val cancelled = exchange()
        val e = cancelled.issue(listOf(model), UUID(0, 14), 0)!!
        check(cancelled.cancel(1) && cancelled.received(e.ticket, 2, complete) == E.Event.STALE)
        println("ASSESSMENT_BODY_OK")
    }
}
