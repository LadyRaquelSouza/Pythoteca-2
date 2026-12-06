package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding as B
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore as S
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage as U
import java.io.File
import java.util.UUID

internal object AssessmentPendingStoreCheck {
    fun run(context: Context) {
        // Isolated application data directory via ContextWrapper; never touch production slot.
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "pending-check-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        try {
            val key = B.Key(UUID(0, 1), UUID(0, 2), "a".repeat(40), "rev-0001",
                "b".repeat(64), 1, "c".repeat(64), U.Purpose.RECOVERY)
            val store = S(isolated)
            check(store.load() == null && store.recover() == null)
            val pending = store.create(key)!!
            check(store.create(key) == null && store.recover() == pending)
            check(S.Codec.decode(S.Codec.encode(pending)) == pending)
            val identity = key.identity(UUID(0, 3), 1)
            check(!pending.accepts(identity))
            check(store.issue(pending, identity.copy(rubricRevision = 2)) == null)
            check(store.issue(pending, identity.copy(generation = 2)) == null)
            val flight = store.issue(pending, identity)!!
            check(flight.accepts(identity) && store.issue(pending, identity) == null)
            check(S(isolated).load() == flight)
            val interrupted = S(isolated).recover()!!
            check(interrupted.phase == S.Phase.INTERRUPTED && !interrupted.accepts(identity))
            check(S(isolated).recover() == interrupted)
            check(store.issue(interrupted, identity) == null)
            check(store.issue(interrupted, identity.copy(generation = 2)) == null)
            val nextId = key.identity(UUID(0, 4), 2)
            val next = store.issue(interrupted, nextId)!!
            check(next.accepts(nextId) && !next.accepts(identity))
            val cancelled = store.cancel(next)!!
            check(cancelled.phase == S.Phase.CANCELLED && !cancelled.accepts(nextId))
            check(store.cancel(next) == null && store.issue(cancelled, nextId) == null)
            check(S(isolated).recover() == cancelled && store.create(key) == null)
            val raw = S.Codec.encode(cancelled)
            check(S.Codec.decode(raw) == cancelled)
            check(runCatching { S.Codec.decode(raw.copyOf(raw.size - 1)) }.isFailure)
            check(runCatching { S.Codec.decode(ByteArray(S.Codec.MAX_BYTES + 1)) }.isFailure)
            raw[10] = (raw[10].toInt() xor 1).toByte()
            check(runCatching { S.Codec.decode(raw) }.isFailure)
            File(dir, "assessment-pending-v1").writeBytes(raw)
            check(runCatching { store.load() }.isFailure)
            check(runCatching { store.create(key) }.isFailure)
            println("ASSESSMENT_PENDING_STORE_OK")
            AssessmentPendingCoordinatorCheck.run(context)
        } finally {
            check(dir.deleteRecursively())
        }
    }
}
