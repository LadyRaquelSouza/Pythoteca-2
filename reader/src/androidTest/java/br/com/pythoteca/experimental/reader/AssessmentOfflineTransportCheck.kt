package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentContract
import br.com.pythoteca.experimental.reader.assessment.AssessmentExchange
import br.com.pythoteca.experimental.reader.assessment.AssessmentOfflineTransport
import br.com.pythoteca.experimental.reader.assessment.AssessmentRoute
import br.com.pythoteca.experimental.reader.assessment.AssessmentTransportPolicy
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage
import br.com.pythoteca.experimental.reader.assessment.AssessmentWire
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal object AssessmentOfflineTransportCheck {
    private val request = AssessmentTransportPolicy.Request.fixture(
        AssessmentContract.AcademicRequest("Synthetic question", "Synthetic criterion", "Synthetic answer"))
    private val valid = """{"result":"correta","feedback":"FIXTURE"}""".toByteArray()
    private val type = "Content-Type" to "application/json"
    private val length = "Content-Length" to valid.size.toString()

    private class Fixture(
        private val code: Int = 200,
        private val metadata: List<Pair<String, String>> = listOf(type, length),
        private val abortThrows: Boolean = false,
        private val responseThrows: Boolean = false,
        private val abortSignal: CountDownLatch = CountDownLatch(1),
        private val source: () -> InputStream = { valid.inputStream() }
    ) {
        val opened = AtomicInteger()
        val responses = AtomicInteger()
        val closed = AtomicInteger()
        val envelopesClosed = AtomicInteger()
        val aborts = AtomicInteger()
        val call = AssessmentOfflineTransport.Call(AssessmentOfflineTransport {
            object : AssessmentOfflineTransport.Handle {
                override fun response(): AssessmentOfflineTransport.Envelope {
                    responses.incrementAndGet()
                    if (responseThrows) throw IOException("synthetic")
                    return object : AssessmentOfflineTransport.Envelope {
                        override val status = code
                        override val headers = metadata
                        override fun openBody(): InputStream {
                            opened.incrementAndGet()
                            val input = source()
                            return object : InputStream() {
                                override fun read() = input.read()
                                override fun read(b: ByteArray, off: Int, len: Int) =
                                    input.read(b, off, len)
                                override fun close() {
                                    closed.incrementAndGet()
                                    input.close()
                                }
                            }
                        }
                        override fun close() {
                            envelopesClosed.incrementAndGet()
                        }
                    }
                }
                override fun abort() {
                    aborts.incrementAndGet()
                    abortSignal.countDown()
                    if (abortThrows) throw IOException("synthetic")
                }
            }
        }, request)
    }

    private class Probe {
        private val scope = AssessmentContract.Scope("java", AssessmentContract.Mode.CONTEXTUAL)
        private val model = AssessmentContract.Model("synthetic", "synthetic", "offline", scope,
            approved = true, consented = true, credentialReady = true,
            price = AssessmentContract.Price.VERIFIED_FREE,
            availability = AssessmentContract.Availability.AVAILABLE)
        val candidate = AssessmentRoute.Candidate(model,
            AssessmentUsage.QuotaScope("synthetic", UUID(0, 1), "offline"))
        val other = candidate.copy(model = model.copy(id = "alternate"))
        val exchange = AssessmentExchange(AssessmentRoute(UUID(0, 2), "1".repeat(64), 1,
            AssessmentUsage.Purpose.DIAGNOSTIC, scope, 2, true), 30)
        val pending = requireNotNull(exchange.issue(listOf(candidate), UUID(0, 3), 100))
    }

    fun run() {
        normalAndMetadata()
        responseBounds()
        blockedTermination(atDeadline = false)
        blockedTermination(atDeadline = true)
        checkedAtDelivery()
    }

    private fun normalAndMetadata() {
        val normal = Fixture()
        val p = Probe()
        val result = normal.call.run()
        check(normal.opened.get() == 1 && normal.closed.get() == 1 && normal.envelopesClosed.get() == 1)
        check(p.exchange.receivedOffline(p.pending.ticket, 101, result) == AssessmentExchange.Event.ACCEPTED)
        check(p.exchange.view().result ==
            AssessmentContract.Result.Academic(AssessmentContract.Verdict.CORRECT))
        check(p.exchange.receivedOffline(p.pending.ticket, 102, result) == AssessmentExchange.Event.STALE)

        val failures = listOf(
            Fixture(code = 302) to AssessmentContract.Failure.SECURITY_REJECTED,
            Fixture(metadata = listOf(type, "Content-Length" to "0")) to AssessmentContract.Failure.INVALID_RESPONSE,
            Fixture(metadata = listOf(type, "Content-Length" to "32769")) to AssessmentContract.Failure.INVALID_RESPONSE,
            Fixture(metadata = listOf(type, "content-type" to "application/json")) to
                AssessmentContract.Failure.SECURITY_REJECTED,
            Fixture(code = 429) to AssessmentContract.Failure.RATE_LIMITED,
            Fixture(code = 504) to AssessmentContract.Failure.TIMEOUT
        )
        for ((fixture, failure) in failures) {
            val probe = Probe()
            val completion = fixture.call.run()
            check(completion == AssessmentOfflineTransport.Completion.Rejected(failure))
            check(fixture.opened.get() == 0 && fixture.closed.get() == 0 && fixture.envelopesClosed.get() == 1)
            check(probe.exchange.receivedOffline(probe.pending.ticket, 101, completion) ==
                AssessmentExchange.Event.ACCEPTED)
            check(probe.exchange.view().result == AssessmentContract.Result.Technical(failure))
            check(probe.exchange.view().exhaustedScopes == 0)
            check(probe.exchange.issue(listOf(probe.other), UUID(0, 4), 102) == null)
        }

        val unstarted = Fixture()
        check(unstarted.call.abort() && !unstarted.call.abort())
        check(unstarted.call.run() == AssessmentOfflineTransport.Completion.Aborted)
        check(unstarted.responses.get() == 0 && unstarted.aborts.get() == 1)

        val notOpened = Fixture(responseThrows = true)
        check(notOpened.call.run() ==
            AssessmentOfflineTransport.Completion.Rejected(AssessmentContract.Failure.IO_FAILURE))
        check(notOpened.opened.get() == 0 && notOpened.envelopesClosed.get() == 0)

        val closeFailure = Fixture(source = {
            object : ByteArrayInputStream(valid) {
                override fun close() { throw IOException("synthetic cleanup") }
            }
        })
        check(closeFailure.call.run() ==
            AssessmentOfflineTransport.Completion.Rejected(AssessmentContract.Failure.IO_FAILURE))
        check(closeFailure.closed.get() == 1 && closeFailure.envelopesClosed.get() == 1)
    }

    private fun responseBounds() {
        val max = AssessmentWire.MAX_RESPONSE_BYTES
        for (extra in listOf(0, 1)) {
            val body = valid + ByteArray(max - valid.size + extra) { ' '.code.toByte() }
            var consumed = 0
            val fixture = Fixture(metadata = listOf(type), source = {
                object : ByteArrayInputStream(body) {
                    override fun read(): Int = super.read().also { if (it != -1) consumed++ }
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { if (it > 0) consumed += it }
                }
            })
            val probe = Probe()
            check(probe.exchange.receivedOffline(probe.pending.ticket, 110, fixture.call.run()) ==
                AssessmentExchange.Event.ACCEPTED)
            val expected = if (extra == 0)
                AssessmentContract.Result.Academic(AssessmentContract.Verdict.CORRECT)
            else AssessmentContract.Result.Technical(AssessmentContract.Failure.INVALID_RESPONSE)
            check(probe.exchange.view().result == expected)
            check(fixture.closed.get() == 1 && fixture.envelopesClosed.get() == 1 && consumed == max + extra)
        }
    }

    private fun blockedTermination(atDeadline: Boolean) {
        val entered = CountDownLatch(1)
        val abortSignal = CountDownLatch(1)
        val p = Probe() // This calling thread is the single exchange owner.
        val fixture = Fixture(abortThrows = atDeadline, abortSignal = abortSignal, source = {
            object : InputStream() {
                override fun read(): Int {
                    entered.countDown()
                    check(abortSignal.await(10, TimeUnit.SECONDS))
                    throw IOException("synthetic blocked read interrupted")
                }
                override fun close() { if (atDeadline) throw IOException("synthetic cleanup") }
            }
        })
        // In this test the only normal release for the read is the transport's abort.
        val io = Executors.newSingleThreadExecutor()
        val control = Executors.newSingleThreadExecutor()
        try {
            val reading = io.submit<AssessmentOfflineTransport.Completion> { fixture.call.run() }
            check(entered.await(5, TimeUnit.SECONDS) && !reading.isDone)
            val now = if (atDeadline) p.pending.deadlineMillis else p.pending.deadlineMillis - 1
            val reason = if (atDeadline) {
                check(!p.exchange.expire(now - 1))
                check(p.exchange.expire(now))
                AssessmentContract.Failure.TIMEOUT
            } else {
                check(p.exchange.cancel(now))
                AssessmentContract.Failure.CANCELLED
            }
            check(p.exchange.waiting() == null && !reading.isDone)
            val abort = control.submit<Boolean> { fixture.call.abort() }
            check(abort.get(5, TimeUnit.SECONDS))
            check(reading.get(5, TimeUnit.SECONDS) == AssessmentOfflineTransport.Completion.Aborted)
            check(!fixture.call.abort() && fixture.aborts.get() == 1)
            check(fixture.opened.get() == 1 && fixture.closed.get() == 1 && fixture.envelopesClosed.get() == 1)
            val late = Fixture().call.run()
            check(p.exchange.receivedOffline(p.pending.ticket, now + 1, late) == AssessmentExchange.Event.STALE)
            check(p.exchange.receivedOffline(p.pending.ticket, now + 2, late) == AssessmentExchange.Event.STALE)
            check(p.exchange.view().result == AssessmentContract.Result.Technical(reason))
            check(p.exchange.view().exhaustedScopes == 0)
            check(p.exchange.issue(listOf(p.other), UUID(0, 5), now + 3) == null)
        } finally {
            abortSignal.countDown()
            io.shutdownNow()
            control.shutdownNow()
        }
    }

    private fun checkedAtDelivery() {
        val p = Probe()
        val result = Fixture().call.run()
        check(p.exchange.receivedOffline(p.pending.ticket, p.pending.deadlineMillis, result) ==
            AssessmentExchange.Event.TIMED_OUT)
        check(p.exchange.view().result ==
            AssessmentContract.Result.Technical(AssessmentContract.Failure.TIMEOUT))
    }
}
