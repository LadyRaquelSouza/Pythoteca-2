package br.com.pythoteca.experimental.reader

import java.io.*
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Private user data, plaintext. Checksums detect damage, not authenticity.
 * Streaming envelope; caller owns streams. Verification never writes live state.
 */
internal object ReviewNumericBackup {
    private val magic = "PYTHNBK1".toByteArray(Charsets.US_ASCII)
    private const val MAX_ARCHIVED = 1000
    private const val MAX_PAYLOAD = 66L * 1024 * 1024
    data class Receipt(val archived: Int, val hasActive: Boolean, val payloadBytes: Long, val sha256: String,
                       val round: ReviewNumericRoundState.State? = null)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    fun write(destination: OutputStream, archived: Int, active: ReviewNumericCodec.Saved?,
              round: ReviewNumericRoundState.State? = null,
              record: (Int) -> ReviewNumericCodec.Saved): Receipt {
        require(archived in 0..MAX_ARCHIVED)
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestOutputStream(destination,digest)
        val out = DataOutputStream(hashed)
        out.write(magic)
        out.writeInt(if (round == null) 1 else 2)
        out.writeInt(archived)
        out.writeBoolean(active != null)
        val seen = HashSet<String>()
        var reserved: ReviewNumericCodec.Saved? = null
        var activeRecord: ReviewNumericCodec.Saved? = null
        var previous: String? = null
        var total = 0L
        fun emit(saved: ReviewNumericCodec.Saved, archivedRecord: Boolean) {
            require(seen.add(saved.sessionId))
            if (!archivedRecord) activeRecord = saved
            if (saved.sessionId == round?.pending?.sessionId) reserved = saved
            require(!archivedRecord || saved.attempt.finished)
            if (archivedRecord) {
                require(previous == null || previous!! < saved.sessionId)
                previous = saved.sessionId
            }
            val bytes = ReviewNumericCodec.encode(saved)
            total += bytes.size
            require(total <= MAX_PAYLOAD)
            out.writeInt(bytes.size)
            out.write(bytes)
        }
        repeat(archived) { emit(record(it),true) }
        if (active != null) emit(active,false)
        validateLink(round,activeRecord,reserved?.attempt?.spec)
        if (round != null) {
            val bytes = ReviewNumericRoundState.encode(round)
            out.writeInt(bytes.size)
            out.write(bytes)
        }
        val checksum = digest.digest()
        hashed.on(false)
        out.write(checksum)
        out.flush()
        return Receipt(archived,active != null,total,hex(checksum),round)
    }

    private fun validateLink(round: ReviewNumericRoundState.State?,
                             active: ReviewNumericCodec.Saved?, reserved: ReviewNumeric.Spec?) {
        if (round == null) return
        val pending = round.pending
        if (pending == null) {
            require(active == null)
            return
        }
        val spec = ReviewNumeric.Spec(ReviewNumeric.VERSION,round.request.family,pending.value)
        require(reserved == null || reserved == spec)
        require(active == null || (active.sessionId == pending.sessionId && active.attempt.spec == spec))
    }

    /** Full validation before any future restore. Reads one bounded record at a time.
     * No callback exposes unverified partial records or private drafts.
     */
    fun verify(source: InputStream): Receipt = parse(source) { _, _ -> }

    /** Only for isolated staging; callback records are not globally verified until return. */
    internal fun parse(source: InputStream, stage: (ReviewNumericCodec.Saved, Boolean) -> Unit): Receipt {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestInputStream(source,digest)
        val input = DataInputStream(hashed)
        val header = ByteArray(magic.size)
        input.readFully(header)
        require(header.contentEquals(magic))
        val version = input.readInt()
        require(version in 1..2)
        val count = input.readInt()
        require(count in 0..MAX_ARCHIVED)
        val active = when (input.readUnsignedByte()) {
            0 -> false
            1 -> true
            else -> throw IllegalArgumentException("Invalid active flag")
        }
        val seen = HashSet<String>()
        val identities = HashMap<String,ReviewNumeric.Spec>()
        var activeRecord: ReviewNumericCodec.Saved? = null
        var previous: String? = null
        var total = 0L
        repeat(count + if (active) 1 else 0) { index ->
            val size = input.readInt()
            require(size in 48..ReviewNumericCodec.MAX_BYTES)
            total += size
            require(total <= MAX_PAYLOAD)
            val bytes = ByteArray(size)
            input.readFully(bytes)
            val saved = ReviewNumericCodec.decode(bytes)
            require(seen.add(saved.sessionId))
            identities[saved.sessionId] = saved.attempt.spec
            if (index >= count) activeRecord = saved
            require(index >= count || saved.attempt.finished)
            if (index < count) {
                require(previous == null || previous!! < saved.sessionId)
                previous = saved.sessionId
            }
            stage(saved,index >= count)
        }
        val round = if (version == 2) {
            val size = input.readInt()
            require(size in 48..ReviewNumericRoundState.MAX_BYTES)
            val bytes = ByteArray(size)
            input.readFully(bytes)
            ReviewNumericRoundState.decode(bytes)
        } else null
        validateLink(round,activeRecord,round?.pending?.sessionId?.let { identities[it] })
        val actual = digest.digest()
        hashed.on(false)
        val expected = ByteArray(32)
        input.readFully(expected)
        require(MessageDigest.isEqual(actual,expected) && input.read() == -1)
        return Receipt(count,active,total,hex(actual),round)
    }
}
