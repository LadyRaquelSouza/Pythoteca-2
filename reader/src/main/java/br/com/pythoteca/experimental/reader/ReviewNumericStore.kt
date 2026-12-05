package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import java.io.*
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

/** Private plaintext checkpoint. Digest detects corruption, not authenticity. */
internal object ReviewNumericCodec {
    const val MAX_BYTES = 2*1024*1024
    private val magic = "PYTHNUM1".toByteArray(Charsets.US_ASCII)
    data class Saved(val sessionId: String, val generation: Long,
                     val attempt: ReviewNumericAttempt.Snapshot)

    private fun validate(saved: Saved) {
        require(UUID.fromString(saved.sessionId).toString() == saved.sessionId)
        require(saved.generation >= 0)
        ReviewNumericAttempt.restore(saved.attempt)
    }
    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }
    private fun DataInputStream.text(max: Int): String {
        val count = readInt()
        require(count in 0..max*4 && count <= available())
        val bytes = ByteArray(count)
        readFully(bytes)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes)).toString().also { require(it.length <= max) }
    }
    fun encode(saved: Saved): ByteArray {
        validate(saved)
        val buffer = ByteArrayOutputStream()
        val a = saved.attempt
        DataOutputStream(buffer).use { out ->
            out.write(magic)
            out.writeInt(1)
            out.text(saved.sessionId)
            out.writeLong(saved.generation)
            out.writeInt(a.version)
            out.writeInt(a.spec.version)
            out.writeInt(a.spec.family.sourceBase)
            out.writeInt(a.spec.family.targetBase)
            out.writeInt(a.spec.family.width)
            out.writeInt(a.spec.value)
            out.text(a.answer)
            out.text(a.notes)
            out.text(a.status.name)
            out.writeBoolean(a.finished)
            out.writeInt(a.priorErrors.size)
            a.priorErrors.forEach { out.text(it.answer); out.text(it.notes) }
        }
        val payload = buffer.toByteArray()
        require(payload.size <= MAX_BYTES-32)
        return payload+MessageDigest.getInstance("SHA-256").digest(payload)
    }
    fun decode(bytes: ByteArray): Saved {
        require(bytes.size in 48..MAX_BYTES)
        val payload = bytes.copyOfRange(0,bytes.size-32)
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(payload),
            bytes.copyOfRange(bytes.size-32,bytes.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val header = ByteArray(8)
            input.readFully(header)
            require(header.contentEquals(magic) && input.readInt() == 1)
            val id = input.text(36)
            val generation = input.readLong()
            val version = input.readInt()
            val specVersion = input.readInt()
            val family = ReviewNumeric.Family(input.readInt(),input.readInt(),input.readInt())
            val spec = ReviewNumeric.Spec(specVersion,family,input.readInt())
            val answer = input.text(ReviewNumericAttempt.MAX_ANSWER)
            val notes = input.text(ReviewNumericAttempt.MAX_NOTES)
            val status = ReviewNumericAttempt.Status.valueOf(input.text(16))
            val finished = when (input.readUnsignedByte()) {
                0 -> false
                1 -> true
                else -> error("Invalid flag")
            }
            val count = input.readInt()
            require(count in 0..ReviewNumericAttempt.MAX_PRIOR_ERRORS)
            val errors = List(count) {
                ReviewNumericAttempt.Failed(input.text(ReviewNumericAttempt.MAX_ANSWER),
                    input.text(ReviewNumericAttempt.MAX_NOTES))
            }
            require(input.available() == 0)
            Saved(id,generation,ReviewNumericAttempt.Snapshot(version,spec,answer,notes,status,
                java.util.List.copyOf(errors),finished)).also { validate(it) }
        }
    }
}

/** Experimental single active numeric slot. Process-local lock; worker thread only.
 * No deletion or archival until a durable history contract exists.
 */
internal class ReviewNumericStore(context: Context, name: String = "review-numeric-active-v1") {
    private val file: AtomicFile
    init {
        require(name.matches(Regex("[a-z0-9-]{1,64}")))
        file = AtomicFile(File(context.applicationContext.noBackupFilesDir,name))
    }
    private fun read(): ReviewNumericCodec.Saved? {
        val base = file.baseFile
        val bak = File(base.path+".bak")
        val pending = File(base.path+".new")
        val noFollow = java.nio.file.LinkOption.NOFOLLOW_LINKS
        fun exists(f: File) = java.nio.file.Files.exists(f.toPath(),noFollow)
        if (!exists(base) && !exists(bak)) {
            check(!exists(pending)) { "Uncommitted numeric checkpoint" }
            return null
        }
        require(listOf(base,bak,pending).all {
            !exists(it) || java.nio.file.Files.isRegularFile(it.toPath(),noFollow)
        })
        return file.openRead().use { ReviewNumericCodec.decode(it.readNBytes(ReviewNumericCodec.MAX_BYTES+1)) }
    }
    fun load(): ReviewNumericCodec.Saved? = synchronized(lock) { read() }

    fun start(spec: ReviewNumeric.Spec): ReviewNumericCodec.Saved? = synchronized(lock) {
        if (read() != null) return@synchronized null
        val saved = ReviewNumericCodec.Saved(UUID.randomUUID().toString(),0,
            ReviewNumericAttempt(spec).snapshot())
        write(saved)
        saved
    }
    sealed interface Action {
        data class Answer(val value: String): Action
        data class Notes(val value: String): Action
        data object Submit: Action
        data object Retry: Action
        data object Finish: Action
    }
    data class Update(val saved: ReviewNumericCodec.Saved,
                      val submission: ReviewNumericAttempt.Submission? = null)
    /** Reconstruct and apply exactly one legal transition to a private candidate.
     * Publish only after durable file write and readback; stale callers are rejected.
     */
    fun apply(expected: ReviewNumericCodec.Saved, action: Action): Update? = synchronized(lock) {
        val current = read() ?: return@synchronized null
        if (current != expected || current.generation == Long.MAX_VALUE) return@synchronized null
        val attempt = ReviewNumericAttempt.restore(current.attempt)
        var submission: ReviewNumericAttempt.Submission? = null
        val accepted = when (action) {
            is Action.Answer -> attempt.answer(action.value)
            is Action.Notes -> attempt.notes(action.value)
            Action.Submit -> {
                submission = attempt.submit()
                submission != ReviewNumericAttempt.Submission.REJECTED
            }
            Action.Retry -> attempt.retry()
            Action.Finish -> if (current.attempt.finished) false else { attempt.finish(); true }
        }
        if (!accepted) return@synchronized null
        val snapshot = attempt.snapshot()
        if (snapshot == current.attempt) return@synchronized Update(current,submission)
        val next = current.copy(generation=current.generation+1,attempt=snapshot)
        write(next)
        Update(next,submission)
    }
    private fun write(saved: ReviewNumericCodec.Saved) {
        val bytes = ReviewNumericCodec.encode(saved)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        check(read() == saved) { "Numeric checkpoint readback failed" }
    }
    companion object { private val lock = Any() }
}
