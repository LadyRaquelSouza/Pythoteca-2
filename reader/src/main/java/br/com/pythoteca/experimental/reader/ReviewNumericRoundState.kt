package br.com.pythoteca.experimental.reader

import java.io.*
import java.security.MessageDigest
import java.util.UUID

/** A reserved exercise is committed before the active checkpoint is created.
 * Its session identity permits safe replay after interruption.
 */
internal object ReviewNumericRoundState {
    private val magic = "PYTHRND1".toByteArray(Charsets.US_ASCII)
    const val MAX_BYTES = 300000
    data class Reservation(val sessionId: String,val value: Int)
    data class State(val id: String,val request: ReviewNumericRounds.Request,
                     val used: Set<Int> = emptySet(),val pending: Reservation? = null,
                     val exhausted: Boolean = false)
    private fun validate(s: State) {
        require(UUID.fromString(s.id).toString() == s.id && s.request.count == 1)
        val size = 1 shl s.request.bits
        require(s.used.size <= size)
        fun valid(value: Int): Boolean = value in 0 until size &&
            (s.request.family.width == 0 ||
                ReviewNumeric.format(value,s.request.family.sourceBase).length <= s.request.family.width)
        require(s.used.all { valid(it) })
        s.pending?.let {
            require(UUID.fromString(it.sessionId).toString() == it.sessionId)
            require(it.value in s.used && !s.exhausted)
        }
    }
    fun encode(s: State): ByteArray {
        validate(s)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.write(magic); out.writeInt(1); out.writeUTF(s.id)
            val r = s.request
            out.writeInt(r.family.sourceBase); out.writeInt(r.family.targetBase)
            out.writeInt(r.family.width); out.writeInt(r.bits); out.writeLong(r.seed)
            out.writeUTF(r.mode.name); out.writeInt(s.used.size)
            s.used.sorted().forEach { out.writeInt(it) }
            out.writeBoolean(s.pending != null)
            s.pending?.let { out.writeUTF(it.sessionId); out.writeInt(it.value) }
            out.writeBoolean(s.exhausted)
        }
        val bytes = buffer.toByteArray()
        require(bytes.size <= MAX_BYTES-32)
        return bytes+MessageDigest.getInstance("SHA-256").digest(bytes)
    }
    fun decode(bytes: ByteArray): State {
        require(bytes.size in 48..MAX_BYTES)
        val payload = bytes.copyOfRange(0,bytes.size-32)
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(payload),
            bytes.copyOfRange(bytes.size-32,bytes.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val header = ByteArray(8); input.readFully(header)
            require(header.contentEquals(magic) && input.readInt() == 1)
            val id = input.readUTF()
            val family = ReviewNumeric.Family(input.readInt(),input.readInt(),input.readInt())
            val request = ReviewNumericRounds.Request(family,input.readInt(),input.readLong(),
                ReviewNumericRounds.Mode.valueOf(input.readUTF()))
            val count = input.readInt()
            require(count in 0..(1 shl request.bits))
            val used = LinkedHashSet<Int>()
            var previous = -1
            repeat(count) {
                val value = input.readInt()
                require(value > previous && used.add(value))
                previous = value
            }
            fun flag() = when(input.readUnsignedByte()) { 0 -> false; 1 -> true; else -> error("Invalid flag") }
            val pending = if (flag()) Reservation(input.readUTF(),input.readInt()) else null
            val exhausted = flag()
            require(input.available() == 0)
            State(id,request,java.util.Set.copyOf(used),pending,exhausted).also { validate(it) }
        }
    }
}
