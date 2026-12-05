package br.com.pythoteca.experimental.reader.assessment

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** H2b.1: bounded experimental JSON boundary, not a provider protocol.
 * Request contains only academic fields. Response accepts only an exact verdict
 * and an optional bounded feedback string, discarded before academic projection.
 * Never interprets model text as a technical failure or instruction.
 */
internal object AssessmentWire {
    const val MAX_REQUEST_BYTES = 262144
    const val MAX_RESPONSE_BYTES = 32768
    private const val MAX_FEEDBACK = 4096

    private fun validText(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i++]
            if (c == '\u0000') return false
            if (Character.isHighSurrogate(c)) {
                if (i == s.length || !Character.isLowSurrogate(s[i++])) return false
            } else if (Character.isLowSurrogate(c)) return false
        }
        return true
    }

    private fun quote(s: String): String {
        require(validText(s)) { "Invalid academic text" }
        return buildString {
            append('"')
            for (c in s) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 32) {
                    append("\\u")
                    append(c.code.toString(16).padStart(4, '0'))
                } else append(c)
            }
            append('"')
        }
    }

    fun encodeRequest(request: AssessmentContract.AcademicRequest): ByteArray {
        val json = "{\"prompt\":" + quote(request.prompt) +
            ",\"criteria\":" + quote(request.criteria) +
            ",\"response\":" + quote(request.response) +
            ",\"context\":" + quote(request.context) + "}"
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size <= MAX_REQUEST_BYTES) { "Request too large" }
        return bytes
    }

    fun decodeResponse(bytes: ByteArray): AssessmentContract.Result {
        val invalid = AssessmentContract.Result.Technical(AssessmentContract.Failure.INVALID_RESPONSE)
        if (bytes.isEmpty() || bytes.size > MAX_RESPONSE_BYTES) return invalid
        return try {
            val text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
            val fields = FlatObject(text).parse()
            if (fields.keys != setOf("result") && fields.keys != setOf("result", "feedback"))
                return invalid
            if (fields["feedback"]?.let { it.length > MAX_FEEDBACK || !validText(it) } == true)
                return invalid
            val verdict = when (fields["result"]) {
                "correta" -> AssessmentContract.Verdict.CORRECT
                "parcial" -> AssessmentContract.Verdict.PARTIAL
                "incorreta" -> AssessmentContract.Verdict.INCORRECT
                "inconclusiva" -> AssessmentContract.Verdict.INCONCLUSIVE
                else -> return invalid
            }
            AssessmentContract.Result.Academic(verdict)
        } catch (_: java.nio.charset.CharacterCodingException) {
            invalid
        } catch (_: IllegalArgumentException) {
            invalid
        }
    }

    /** Intentionally limited grammar: one flat object of unique string pairs.
     * No recursion, number coercion, arrays, null, duplicate fields or trailing text.
     */
    private class FlatObject(private val text: String) {
        private var p = 0
        private fun ws() {
            while (p < text.length && text[p] in " \t\r\n") p++
        }
        private fun take(c: Char) {
            require(p < text.length && text[p++] == c) { "Invalid response" }
        }
        private fun string(): String {
            take('"')
            val out = StringBuilder()
            while (p < text.length) {
                val c = text[p++]
                when {
                    c == '"' -> {
                        val s = out.toString()
                        require(validText(s)) { "Invalid response" }
                        return s
                    }
                    c == '\\' -> {
                        require(p < text.length)
                        when (val e = text[p++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(p + 4 <= text.length)
                                var n = 0
                                repeat(4) {
                                    val h = text[p++]
                                    val digit = when (h) {
                                        in '0'..'9' -> h - '0'
                                        in 'a'..'f' -> h - 'a' + 10
                                        in 'A'..'F' -> h - 'A' + 10
                                        else -> throw IllegalArgumentException("Invalid response")
                                    }
                                    n = n * 16 + digit
                                }
                                out.append(n.toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid response")
                        }
                    }
                    c.code < 32 -> throw IllegalArgumentException("Invalid response")
                    else -> out.append(c)
                }
                require(out.length <= MAX_FEEDBACK)
            }
            throw IllegalArgumentException("Invalid response")
        }
        fun parse(): Map<String, String> {
            ws()
            take('{')
            ws()
            val fields = LinkedHashMap<String, String>()
            while (true) {
                require(fields.size < 2)
                val key = string()
                require(key == "result" || key == "feedback")
                ws()
                take(':')
                ws()
                val value = string()
                require(fields.put(key, value) == null)
                ws()
                require(p < text.length)
                if (text[p] == '}') {
                    p++
                    break
                }
                take(',')
                ws()
            }
            ws()
            require(p == text.length)
            return fields
        }
    }
}
