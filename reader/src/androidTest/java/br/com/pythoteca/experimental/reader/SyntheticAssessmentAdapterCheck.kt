package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentContract
import br.com.pythoteca.experimental.reader.assessment.AssessmentExchange
import br.com.pythoteca.experimental.reader.assessment.AssessmentOfflineTransport
import br.com.pythoteca.experimental.reader.assessment.AssessmentRoute
import br.com.pythoteca.experimental.reader.assessment.AssessmentTransportPolicy
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage
import br.com.pythoteca.experimental.reader.assessment.AssessmentWire
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal object SyntheticAssessmentAdapterCheck {
    private val academic = AssessmentContract.AcademicRequest(
        "Synthetic question", "Synthetic criterion", "Synthetic answer")
    private val request = AssessmentTransportPolicy.Request.fixture(academic)
    private val valid = """{"result":"correta","feedback":"FIXTURE"}""".toByteArray()
    private val type = "Content-Type" to "application/json"
    private val length = "Content-Length" to valid.size.toString()

    private enum class Stage { METADATA_OPEN, METADATA_READ, BODY_OPEN, BODY_READ }

    private fun bytes(write: DataOutputStream.() -> Unit): ByteArray {
        val raw = ByteArrayOutputStream()
        DataOutputStream(raw).use { it.write() }
        return raw.toByteArray()
    }

    private fun frame(status: Int, vararg fields: Pair<String, String>): ByteArray = bytes {
        writeShort(status)
        writeByte(fields.size)
        for ((name, value) in fields) {
            writeByte(name.length)
            writeShort(value.length)
            writeBytes(name)
            writeBytes(value)
        }
    }

    private class Fixture(
        private val metadata: ByteArray = frame(200, type, length),
        private val body: ByteArray = valid,
        private val blockedAt: Stage? = null
    ) : SyntheticAssessmentAdapter.Source {
        val entered = CountDownLatch(1)
        private val released = CountDownLatch(1)
        val aborts = AtomicInteger()
        val metadataOpened = AtomicInteger()
        val bodyOpened = AtomicInteger()
        val metadataClosed = AtomicInteger()
        val bodyClosed = AtomicInteger()
        val metadataBytes = AtomicInteger()
        val bodyBytes = AtomicInteger()
        val call = AssessmentOfflineTransport.Call(SyntheticAssessmentAdapter { observed ->
            check(observed === request)
            check(observed.body().contentEquals(AssessmentWire.encodeRequest(academic)))
            this
        }, request)

        private fun access(stage: Stage) {
            if (aborts.get() != 0) throw IOException("synthetic operation aborted")
            if (stage == blockedAt) {
                entered.countDown()
                check(released.await(10, TimeUnit.SECONDS))
                throw IOException("synthetic operation released")
            }
        }

        private fun open(data: ByteArray, open: Stage, read: Stage, opened: AtomicInteger,
                         closed: AtomicInteger, consumed: AtomicInteger): InputStream {
            access(open)
            check(opened.incrementAndGet() == 1)
            return object : InputStream() {
                private var offset = 0
                override fun read(): Int {
                    access(read)
                    if (offset == data.size) return -1
                    consumed.incrementAndGet()
                    return data[offset++].toInt() and 0xff
                }
                override fun close() { check(closed.incrementAndGet() == 1) }
            }
        }

        override fun openMetadata() = open(metadata, Stage.METADATA_OPEN, Stage.METADATA_READ,
            metadataOpened, metadataClosed, metadataBytes)
        override fun openBody() = open(body, Stage.BODY_OPEN, Stage.BODY_READ,
            bodyOpened, bodyClosed, bodyBytes)

        override fun abort() {
            check(aborts.incrementAndGet() == 1)
            released.countDown()
        }

        fun releaseForCleanup() = released.countDown()
    }

    private class Probe {
        private val scope = AssessmentContract.Scope("java", AssessmentContract.Mode.CONTEXTUAL)
        private val model = AssessmentContract.Model("synthetic", "synthetic", "offline", scope,
            approved = true, consented = true, credentialReady = true,
            price = AssessmentContract.Price.VERIFIED_FREE,
            availability = AssessmentContract.Availability.AVAILABLE)
        private val candidate = AssessmentRoute.Candidate(model,
            AssessmentUsage.QuotaScope("synthetic", UUID(0, 1), "offline"))
        val alternate = candidate.copy(model = model.copy(id = "alternate"))
        val exchange = AssessmentExchange(AssessmentRoute(UUID(0, 2), "1".repeat(64), 1,
            AssessmentUsage.Purpose.DIAGNOSTIC, scope, 2, true), 30)
        val pending = requireNotNull(exchange.issue(listOf(candidate), UUID(0, 3), 100))

        fun accept(completion: AssessmentOfflineTransport.Completion): AssessmentContract.Result? {
            check(exchange.receivedOffline(pending.ticket, 101, completion) ==
                AssessmentExchange.Event.ACCEPTED)
            return exchange.view().result
        }
    }

    fun run() {
        acceptsValidAndClosesEvenOnParseFailure()
        acceptsMetadataAtLimits()
        refusesBeforeBodyAcquisition()
        honorsDecodedLimitAndEof()
        for (stage in Stage.entries) {
            blockedTermination(stage, expire = false)
            blockedTermination(stage, expire = true)
        }
    }

    private fun acceptsValidAndClosesEvenOnParseFailure() {
        for ((body, expected) in listOf(
            valid to AssessmentContract.Result.Academic(AssessmentContract.Verdict.CORRECT),
            "{".toByteArray() to AssessmentContract.Result.Technical(
                AssessmentContract.Failure.INVALID_RESPONSE)
        )) {
            val fixture = Fixture(frame(200, type, "Content-Length" to body.size.toString()), body)
            check(fixture.metadataOpened.get() == 0 && fixture.bodyOpened.get() == 0)
            val completion = fixture.call.run()
            check(fixture.bodyOpened.get() == 1 && fixture.bodyBytes.get() == body.size)
            check(fixture.metadataClosed.get() == 1 && fixture.bodyClosed.get() == 1)
            check(Probe().accept(completion) == expected)
        }
    }

    private fun acceptsMetadataAtLimits() {
        val fields = listOf(type, length, "X".repeat(64) to "v".repeat(1024)) +
            (1..29).map { "Fixture-$it" to "" }
        val metadata = frame(200, *fields.toTypedArray())
        val fixture = Fixture(metadata)
        check(Probe().accept(fixture.call.run()) ==
            AssessmentContract.Result.Academic(AssessmentContract.Verdict.CORRECT))
        check(fixture.metadataBytes.get() == metadata.size && fixture.metadataClosed.get() == 1)
        check(fixture.bodyOpened.get() == 1 && fixture.bodyClosed.get() == 1)
    }

    private fun refusesBeforeBodyAcquisition() {
        // Bytes beyond those read are sentinels: the adapter must not pull them.
        val countOverflow = bytes { writeShort(200); writeByte(33); writeByte(255) }
        val nameOverflow = bytes {
            writeShort(200); writeByte(1); writeByte(65); writeShort(0); writeByte(255)
        }
        val valueOverflow = bytes {
            writeShort(200); writeByte(1); writeByte(1); writeShort(1025); writeByte(255)
        }
        val good = frame(200, type)
        val nonAscii = good.copyOf().also { it[6] = 0xff.toByte() }
        for ((metadata, consumed) in listOf(countOverflow to 3, nameOverflow to 6,
            valueOverflow to 6, nonAscii to 7, good.copyOf(good.size - 1) to good.size - 1,
            (good + byteArrayOf(1, 2)) to good.size + 1,
            frame(200, type, "content-type" to "application/json").let { it to it.size },
            frame(302).let { it to it.size }
        )) {
            val fixture = Fixture(metadata)
            check(Probe().accept(fixture.call.run()) ==
                AssessmentContract.Result.Technical(AssessmentContract.Failure.SECURITY_REJECTED))
            check(fixture.metadataBytes.get() == consumed)
            check(fixture.metadataOpened.get() == 1 && fixture.metadataClosed.get() == 1)
            check(fixture.bodyOpened.get() == 0 && fixture.bodyClosed.get() == 0)
        }
    }

    private fun honorsDecodedLimitAndEof() {
        val max = AssessmentWire.MAX_RESPONSE_BYTES
        for (extra in 0..1) {
            val body = valid + ByteArray(max - valid.size + extra) { ' '.code.toByte() }
            val fixture = Fixture(frame(200, type), body)
            val expected = if (extra == 0)
                AssessmentContract.Result.Academic(AssessmentContract.Verdict.CORRECT)
            else AssessmentContract.Result.Technical(AssessmentContract.Failure.INVALID_RESPONSE)
            check(Probe().accept(fixture.call.run()) == expected)
            check(fixture.bodyBytes.get() == max + extra && fixture.bodyClosed.get() == 1)
        }
    }

    private fun blockedTermination(stage: Stage, expire: Boolean) {
        val fixture = Fixture(blockedAt = stage)
        val probe = Probe() // The caller owns the exchange, not either I/O lane.
        val io = Executors.newSingleThreadExecutor()
        val abortLane = Executors.newSingleThreadExecutor()
        try {
            val completion = io.submit<AssessmentOfflineTransport.Completion> { fixture.call.run() }
            check(fixture.entered.await(5, TimeUnit.SECONDS) && !completion.isDone)
            val deadline = probe.pending.deadlineMillis
            val now = if (expire) deadline else deadline - 1
            if (expire) {
                check(!probe.exchange.expire(deadline - 1))
                check(probe.exchange.expire(now))
            } else {
                check(probe.exchange.cancel(now))
            }
            check(probe.exchange.waiting() == null && !completion.isDone)
            check(abortLane.submit<Boolean> { fixture.call.abort() }.get(5, TimeUnit.SECONDS))
            val aborted = completion.get(5, TimeUnit.SECONDS)
            check(aborted == AssessmentOfflineTransport.Completion.Aborted)
            check(!fixture.call.abort() && fixture.aborts.get() == 1)
            check(fixture.metadataClosed.get() == if (stage == Stage.METADATA_OPEN) 0 else 1)
            check(fixture.bodyClosed.get() == if (stage == Stage.BODY_READ) 1 else 0)
            check(probe.exchange.receivedOffline(probe.pending.ticket, now + 1, aborted) ==
                AssessmentExchange.Event.STALE)
            val late = Fixture().call.run()
            check(probe.exchange.receivedOffline(probe.pending.ticket, now + 2, late) ==
                AssessmentExchange.Event.STALE)
            val failure = if (expire) AssessmentContract.Failure.TIMEOUT
            else AssessmentContract.Failure.CANCELLED
            check(probe.exchange.view().result == AssessmentContract.Result.Technical(failure))
            check(probe.exchange.view().exhaustedScopes == 0)
            check(probe.exchange.issue(listOf(probe.alternate), UUID(0, 4), now + 3) == null)
        } finally {
            fixture.releaseForCleanup()
            io.shutdownNow()
            abortLane.shutdownNow()
        }
    }
}
