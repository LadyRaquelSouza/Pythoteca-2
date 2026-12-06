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
    data class Receipt(val archived: Int, val hasActive: Boolean, val payloadBytes: Long, val sha256: String)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    fun write(destination: OutputStream, archived: Int, active: ReviewNumericCodec.Saved?,
              record: (Int) -> ReviewNumericCodec.Saved): Receipt {
        require(archived in 0..MAX_ARCHIVED)
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestOutputStream(destination,digest)
        val out = DataOutputStream(hashed)
        out.write(magic)
        out.writeInt(1)
        out.writeInt(archived)
        out.writeBoolean(active != null)
        val seen = HashSet<String>()
        var previous: String? = null
        var total = 0L
        fun emit(saved: ReviewNumericCodec.Saved, archivedRecord: Boolean) {
            require(seen.add(saved.sessionId))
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
        val checksum = digest.digest()
        hashed.on(false)
        out.write(checksum)
        out.flush()
        return Receipt(archived,active != null,total,hex(checksum))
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
        require(header.contentEquals(magic) && input.readInt() == 1)
        val count = input.readInt()
        require(count in 0..MAX_ARCHIVED)
        val active = when (input.readUnsignedByte()) {
            0 -> false
            1 -> true
            else -> throw IllegalArgumentException("Invalid active flag")
        }
        val seen = HashSet<String>()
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
            require(index >= count || saved.attempt.finished)
            if (index < count) {
                require(previous == null || previous!! < saved.sessionId)
                previous = saved.sessionId
            }
            stage(saved,index >= count)
        }
        val actual = digest.digest()
        hashed.on(false)
        val expected = ByteArray(32)
        input.readFully(expected)
        require(MessageDigest.isEqual(actual,expected) && input.read() == -1)
        return Receipt(count,active,total,hex(actual))
    }
}
