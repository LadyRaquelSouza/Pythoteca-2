package br.com.pythoteca.experimental.reader.assessment

import android.content.Context
import android.util.AtomicFile
import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.util.UUID

/** Experimental single pending slot, separate from academic history. No payload,
 * credential, verdict, provider response or automatic resend. Process-local CAS;
 * no cross-process writer support. Caller owns checkpoint verification.
 */
internal class AssessmentPendingStore(context: Context) {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir,
        "assessment-pending-v1"))
    enum class Phase { PENDING, IN_FLIGHT, INTERRUPTED, CANCELLED, COMPLETED }
    data class Record(val key: AssessmentBinding.Key, val version: Long = 0,
                      val phase: Phase = Phase.PENDING, val generation: Long = 0,
                      val requestId: UUID? = null) {
        init {
            require(version >= 0 && generation in 0..8 && version >= generation)
            require((generation == 0L) == (requestId == null))
            require(phase !in setOf(Phase.IN_FLIGHT, Phase.INTERRUPTED, Phase.COMPLETED) || generation > 0)
            require(phase != Phase.PENDING || generation == 0L)
        }
        fun accepts(identity: AssessmentUsage.EvaluationIdentity): Boolean =
            phase == Phase.IN_FLIGHT && key.accepts(identity) &&
                identity.requestId == requestId && identity.generation == generation
        override fun toString() = "AssessmentPendingStore.Record(redacted)"
    }

    internal object Codec {
        const val MAX_BYTES = 1024
        private val magic = "PYTHAP01".toByteArray(Charsets.US_ASCII)
        private fun DataOutputStream.uuid(id: UUID) {
            writeLong(id.mostSignificantBits); writeLong(id.leastSignificantBits)
        }
        private fun DataInputStream.uuid() = UUID(readLong(), readLong())
        fun encode(record: Record): ByteArray {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out ->
                val k = record.key
                out.write(magic)
                out.uuid(k.attemptId); out.uuid(k.sessionId)
                out.writeUTF(k.publicationRevision); out.writeUTF(k.activityId)
                out.writeUTF(k.activityDigest); out.writeInt(k.rubricRevision)
                out.writeUTF(k.responseDigest); out.writeUTF(k.purpose.name)
                out.writeLong(record.version); out.writeUTF(record.phase.name)
                out.writeLong(record.generation)
                record.requestId?.let { out.uuid(it) }
            }
            val body = bytes.toByteArray()
            return (body + MessageDigest.getInstance("SHA-256").digest(body)).also {
                require(it.size <= MAX_BYTES)
            }
        }
        fun decode(bytes: ByteArray): Record {
            require(bytes.size in 40..MAX_BYTES)
            val body = bytes.copyOfRange(0, bytes.size - 32)
            require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(body),
                bytes.copyOfRange(bytes.size - 32, bytes.size)))
            val result = DataInputStream(ByteArrayInputStream(body)).use { input ->
                val header = ByteArray(magic.size).also { input.readFully(it) }
                require(header.contentEquals(magic))
                val key = AssessmentBinding.Key(input.uuid(), input.uuid(), input.readUTF(),
                    input.readUTF(), input.readUTF(), input.readInt(), input.readUTF(),
                    AssessmentUsage.Purpose.valueOf(input.readUTF()))
                val version = input.readLong()
                val phase = Phase.valueOf(input.readUTF())
                val generation = input.readLong()
                val id = if (generation == 0L) null else input.uuid()
                require(input.read() == -1)
                Record(key, version, phase, generation, id)
            }
            require(encode(result).contentEquals(bytes)) { "Noncanonical pending record" }
            return result
        }
    }

    private fun read(): Record? {
        val base = file.baseFile
        val bak = File(base.path + ".bak")
        val fresh = File(base.path + ".new")
        fun exists(f: File) = Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)
        require(listOf(base, bak, fresh).all {
            !exists(it) || Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS)
        })
        if (!exists(base) && !exists(bak)) {
            check(!exists(fresh)) { "Unconfirmed pending record" }
            return null
        }
        return file.openRead().use { Codec.decode(it.readNBytes(Codec.MAX_BYTES + 1)) }
    }

    private fun write(next: Record): Record {
        val bytes = Codec.encode(next)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        check(read() == next) { "Pending record readback failed" }
        return next
    }

    fun load(): Record? = synchronized(lock) { read() }
    fun create(key: AssessmentBinding.Key): Record? = synchronized(lock) {
        if (read() != null) null else write(Record(key))
    }

    /** Coordinator must prove the old terminal evidence and the new binding
     * against the same committed checkpoint under its exclusive owner.
     * Atomic replacement, never a delete/create window.
     */
    fun replaceTerminal(expected: Record, key: AssessmentBinding.Key): Record? =
        synchronized(lock) {
            val current = read() ?: return@synchronized null
            if (current != expected || current.phase !in setOf(Phase.CANCELLED, Phase.COMPLETED) ||
                current.version == Long.MAX_VALUE || key.attemptId == current.key.attemptId ||
                key.sessionId != current.key.sessionId ||
                key.publicationRevision != current.key.publicationRevision ||
                key.purpose != current.key.purpose) return@synchronized null
            write(Record(key, version = current.version + 1))
        }

    /** Cross-session replacement only after the owner proves the original
     * terminal record against the complete local archive. No delete/create gap.
     */
    fun replaceArchivedTerminal(expected: Record, key: AssessmentBinding.Key): Record? =
        synchronized(lock) {
            val current = read() ?: return@synchronized null
            if (current != expected || current.phase !in setOf(Phase.CANCELLED, Phase.COMPLETED) ||
                current.version == Long.MAX_VALUE || key.attemptId == current.key.attemptId ||
                key.sessionId == current.key.sessionId) return@synchronized null
            write(Record(key, version = current.version + 1))
        }

    /** Explicit issuance after fresh authorization and checkpoint revalidation.
     * Persist before any future send. UUID uniqueness beyond this slot is caller-owned.
     */
    fun issue(expected: Record, identity: AssessmentUsage.EvaluationIdentity): Record? =
        synchronized(lock) {
            val current = read() ?: return@synchronized null
            if (current != expected || current.phase !in setOf(Phase.PENDING, Phase.INTERRUPTED) ||
                current.version == Long.MAX_VALUE || current.generation >= 8 ||
                !current.key.accepts(identity) || identity.generation != current.generation + 1 ||
                identity.requestId == current.requestId) return@synchronized null
            write(current.copy(version = current.version + 1, phase = Phase.IN_FLIGHT,
                generation = identity.generation, requestId = identity.requestId))
        }

    /** Call once on startup under exclusive ownership, before accepting callbacks.
     * Interrupted delivery is uncertain: no resend, no verdict, no quota inference.
     */
    fun recover(): Record? = synchronized(lock) {
        val current = read() ?: return@synchronized null
        if (current.phase != Phase.IN_FLIGHT) return@synchronized current
        check(current.version < Long.MAX_VALUE)
        write(current.copy(version = current.version + 1, phase = Phase.INTERRUPTED))
    }

    fun cancel(expected: Record): Record? = synchronized(lock) {
        val current = read() ?: return@synchronized null
        if (current != expected || current.phase in setOf(Phase.CANCELLED, Phase.COMPLETED) ||
            current.version == Long.MAX_VALUE) return@synchronized null
        write(current.copy(version = current.version + 1, phase = Phase.CANCELLED))
    }

    /** Only the serialized coordinator may call this after verifying the
     * committed checkpoint. This records completion of evidence, not correctness.
     */
    fun complete(expected: Record): Record? = synchronized(lock) {
        val current = read() ?: return@synchronized null
        if (current != expected) return@synchronized null
        if (current.phase == Phase.COMPLETED) return@synchronized current
        if (current.phase !in setOf(Phase.IN_FLIGHT, Phase.INTERRUPTED) ||
            current.version == Long.MAX_VALUE) return@synchronized null
        write(current.copy(version = current.version + 1, phase = Phase.COMPLETED))
    }

    companion object { private val lock = Any() }
}
