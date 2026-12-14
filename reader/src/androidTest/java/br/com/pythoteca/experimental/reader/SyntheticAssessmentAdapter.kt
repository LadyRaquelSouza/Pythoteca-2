package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentOfflineTransport
import br.com.pythoteca.experimental.reader.assessment.AssessmentTransportPolicy
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/** Test-source adapter for a fabricated binary envelope, not HTTP. No sockets,
 * client, provider-specific mapping, or access to the production review flow.
 */
internal class SyntheticAssessmentAdapter(
    private val prepareFixture: (AssessmentTransportPolicy.Request) -> Source
) : AssessmentOfflineTransport {
    /** Factory builds an unopened source. Each stream has one owner. Abort
     * releases blocked acquisition/reads without closing their owned streams.
     */
    interface Source {
        fun openMetadata(): InputStream
        fun openBody(): InputStream
        fun abort()
    }

    override fun prepare(request: AssessmentTransportPolicy.Request): AssessmentOfflineTransport.Handle {
        val source = prepareFixture(request)
        return object : AssessmentOfflineTransport.Handle {
            override fun response(): AssessmentOfflineTransport.Envelope {
                val metadata = source.openMetadata().use { decodeMetadata(DataInputStream(it)) }
                return object : AssessmentOfflineTransport.Envelope {
                    override val status = metadata?.status ?: 0 // fail policy closed
                    override val headers = metadata?.headers.orEmpty()
                    private var opened = false
                    private var closed = false

                    override fun openBody(): InputStream {
                        check(!closed && !opened && metadata != null)
                        opened = true
                        return source.openBody()
                    }

                    // Metadata is already closed. The caller owns any body it opened.
                    override fun close() { closed = true }
                }
            }

            override fun abort() = source.abort()
        }
    }

    private class Metadata(val status: Int, val headers: List<Pair<String, String>>)

    /** Big-endian u16 status, u8 count, then a u8 name length and u16 value
     * length followed by the two ASCII strings for each entry. Bound both
     * lengths before reading either string. The separate metadata stream must
     * end at the last entry. Keep duplicates/order for the existing policy.
     */
    private fun decodeMetadata(input: DataInputStream): Metadata? {
        try {
            val status = input.readUnsignedShort()
            if (status !in 100..599) return null
            val count = input.readUnsignedByte()
            if (count > AssessmentTransportPolicy.MAX_HEADERS) return null
            val headers = ArrayList<Pair<String, String>>(count)
            repeat(count) {
                val nameLength = input.readUnsignedByte()
                val valueLength = input.readUnsignedShort()
                if (nameLength !in 1..AssessmentTransportPolicy.MAX_HEADER_NAME ||
                    valueLength > AssessmentTransportPolicy.MAX_HEADER_VALUE) return null
                val name = readAscii(input, nameLength) ?: return null
                val value = readAscii(input, valueLength) ?: return null
                headers += name to value
            }
            if (input.read() != -1) return null
            return Metadata(status, headers.toList())
        } catch (_: EOFException) {
            return null
        }
    }

    private fun readAscii(input: DataInputStream, length: Int): String? {
        val chars = CharArray(length)
        for (index in chars.indices) {
            val byte = input.readUnsignedByte()
            if (byte > 127) return null
            chars[index] = byte.toChar()
        }
        return chars.concatToString()
    }
}
