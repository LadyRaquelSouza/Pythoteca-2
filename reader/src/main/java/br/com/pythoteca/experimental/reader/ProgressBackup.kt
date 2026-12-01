package br.com.pythoteca.experimental.reader

import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Local data only. Digest detects accidental damage, not authenticity or encryption. */
internal object ProgressBackup {
    private val magic = "PYTHPRG1".toByteArray(Charsets.US_ASCII)
    const val MAX_BYTES = 32 * 1024 * 1024
    private const val MAX_ENTRIES = 100000
    private val exercise = Regex("aula[0-9]{2,8}:[A-Za-z0-9_-]{1,128}")
    private val lesson = Regex("lesson:aula[0-9]{2,8}:(chapter|reading|completed)")

    private fun valid(key: String, value: Any): Boolean {
        if (exercise.matches(key)) return value is String && value.length <= 65536
        if (key.startsWith("history:") && exercise.matches(key.removePrefix("history:")))
            return value is String && value.length <= 65536
        if (lesson.matches(key)) return if (key.endsWith(":chapter")) value is Int && value >= 0 else value is Boolean
        if (key.startsWith("invalid:")) {
            val original = key.removePrefix("invalid:")
            return value is String && value.length <= 65536 &&
                (exercise.matches(original) || lesson.matches(original) ||
                 (original.startsWith("history:") && exercise.matches(original.removePrefix("history:"))))
        }
        return false
    }

    private fun DataOutputStream.text(value: String) {
        val bytes = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(value))
        require(bytes.remaining() <= 262144)
        val raw = ByteArray(bytes.remaining())
        bytes.get(raw)
        writeInt(raw.size)
        write(raw)
    }

    private fun DataInputStream.text(): String {
        val size = readInt()
        require(size in 0..262144 && size <= available())
        val bytes = ByteArray(size)
        readFully(bytes)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }

    fun encode(entries: Map<String, Any>): ByteArray {
        require(entries.size <= MAX_ENTRIES)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.write(magic)
            out.writeInt(1)
            out.writeInt(entries.size)
            for ((key, value) in entries.toSortedMap()) {
                require(valid(key, value))
                out.text(key)
                when (value) {
                    is String -> { out.writeByte(1); out.text(value) }
                    is Int -> { out.writeByte(2); out.writeInt(value) }
                    is Boolean -> { out.writeByte(3); out.writeByte(if (value) 1 else 0) }
                    else -> error("Unsupported backup value")
                }
                require(buffer.size() <= MAX_BYTES - 32)
            }
        }
        val payload = buffer.toByteArray()
        return payload + MessageDigest.getInstance("SHA-256").digest(payload)
    }

    /** Bound reads even when a document provider does not report its size. */
    fun readBounded(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val n = input.read(chunk, 0, minOf(chunk.size, MAX_BYTES - out.size() + 1))
            if (n < 0) break
            if (n == 0) throw IOException("Document stream made no progress")
            require(n <= MAX_BYTES - out.size()) { "Backup exceeds size limit" }
            out.write(chunk, 0, n)
        }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): Map<String, Any> {
        require(bytes.size in 48..MAX_BYTES)
        val payload = bytes.copyOfRange(0, bytes.size - 32)
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(payload),
            bytes.copyOfRange(bytes.size - 32, bytes.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val header = ByteArray(8)
            input.readFully(header)
            require(header.contentEquals(magic) && input.readInt() == 1)
            val count = input.readInt()
            require(count in 0..MAX_ENTRIES)
            val result = linkedMapOf<String, Any>()
            repeat(count) {
                val key = input.text()
                val value: Any = when (input.readUnsignedByte()) {
                    1 -> input.text()
                    2 -> input.readInt()
                    3 -> when (input.readUnsignedByte()) { 0 -> false; 1 -> true; else -> error("Invalid boolean") }
                    else -> error("Unknown backup type")
                }
                require(valid(key, value) && !result.containsKey(key))
                result[key] = value
            }
            require(input.available() == 0)
            result.toMap()
        }
    }
}
