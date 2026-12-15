package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentContract
import br.com.pythoteca.experimental.reader.assessment.AssessmentWire
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** H2e.4c: test-only parity with the Python oracle. Not a transport or provider SDK. */
internal object SyntheticProviderEnvelopeCheck {
    private const val MODEL = "openai/gpt-oss-20b"
    private const val MAX_DEPTH = 12
    private const val MAX_MEMBERS = 64
    private val invalid = AssessmentContract.Result.Technical(AssessmentContract.Failure.INVALID_RESPONSE)
    private val number = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
    private data class NumberToken(val text: String)

    private fun parse(bytes: ByteArray): Any? {
        require(bytes.isNotEmpty() && bytes.size <= AssessmentWire.MAX_RESPONSE_BYTES)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        return FixtureJson(text).read()
    }

    private fun decode(bytes: ByteArray): AssessmentContract.Result {
        return try {
            val root = parse(bytes) as? Map<*, *> ?: return invalid
            if (root["model"] != MODEL) return invalid
            val choices = root["choices"] as? List<*> ?: return invalid
            val choice = choices.singleOrNull() as? Map<*, *> ?: return invalid
            val index = choice["index"] as? NumberToken ?: return invalid
            if (index.text !in setOf("0", "-0") || choice["finish_reason"] != "stop") return invalid
            val message = choice["message"] as? Map<*, *> ?: return invalid
            if (message["role"] != "assistant" ||
                listOf("refusal", "tool_calls", "function_call").any { message[it] != null }
            ) return invalid
            val content = message["content"] as? String ?: return invalid
            val buffer = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(content))
            val body = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val payload = parse(body) as? Map<*, *> ?: return invalid
            if (payload.keys != setOf("result")) return invalid
            AssessmentWire.decodeResponse(body)
        } catch (_: IllegalArgumentException) {
            invalid
        } catch (_: CharacterCodingException) {
            invalid
        }
    }

    private class FixtureJson(private val s: String) {
        private var p = 0
        private fun ws() { while (p < s.length && s[p] in " \t\r\n") p++ }
        private fun take(c: Char): Boolean {
            ws()
            return (s.getOrNull(p) == c).also { if (it) p++ }
        }
        fun read(): Any? = value(0).also { ws(); require(p == s.length) }

        private fun string(): String {
            require(take('"'))
            return buildString {
                while (p < s.length) {
                    val c = s[p++]
                    if (c == '"') return toString()
                    require(c >= ' ')
                    if (c != '\\') append(c)
                    else {
                        require(p < s.length)
                        append(when (val e = s[p++]) {
                            '"', '/', '\\' -> e
                            'b' -> '\b'
                            'f' -> '\u000c'
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            'u' -> {
                                require(s.length - p >= 4)
                                val hex = s.substring(p, p + 4)
                                require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
                                p += 4
                                hex.toInt(16).toChar()
                            }
                            else -> throw IllegalArgumentException("fixture escape")
                        })
                    }
                }
                throw IllegalArgumentException("fixture string")
            }
        }

        private fun value(depth: Int): Any? {
            ws()
            return when (s.getOrNull(p)) {
                '"' -> string()
                '{' -> {
                    require(depth < MAX_DEPTH)
                    p++
                    val map = linkedMapOf<String, Any?>()
                    if (!take('}')) {
                        do {
                            val key = string()
                            require(map.size < MAX_MEMBERS && key !in map && take(':'))
                            map[key] = value(depth + 1)
                        } while (take(','))
                        require(take('}'))
                    }
                    map
                }
                '[' -> {
                    require(depth < MAX_DEPTH)
                    p++
                    val list = mutableListOf<Any?>()
                    if (!take(']')) {
                        do { list.add(value(depth + 1)) } while (take(','))
                        require(take(']'))
                    }
                    list
                }
                'n' -> literal("null", null)
                't' -> literal("true", true)
                'f' -> literal("false", false)
                else -> {
                    val token = number.matchAt(s, p) ?: throw IllegalArgumentException("fixture token")
                    p += token.value.length
                    NumberToken(token.value)
                }
            }
        }

        private fun literal(key: String, value: Any?): Any? {
            require(s.startsWith(key, p))
            p += key.length
            return value
        }
    }

    fun run() {
        val raw = """{"model":"$MODEL","choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"{\"result\":\"parcial\"}"}}]}"""
        fun use(text: String) = decode(text.toByteArray())
        val results = mapOf(
            "parcial" to AssessmentContract.Verdict.PARTIAL,
            "correta" to AssessmentContract.Verdict.CORRECT,
            "incorreta" to AssessmentContract.Verdict.INCORRECT,
            "inconclusiva" to AssessmentContract.Verdict.INCONCLUSIVE
        )
        results.forEach { (word, result) ->
            check(use(raw.replace("parcial", word)) == AssessmentContract.Result.Academic(result))
        }
        val bad = listOf(
            raw.replace("\"index\":0", "\"index\":false"),
            raw.replace("\"index\":0", "\"index\":0.0"),
            raw.replace("\"index\":0", "\"index\":1"),
            raw.replace(MODEL, "other"),
            raw.replace("\"stop\"", "\"length\""),
            raw.replace("\"assistant\"", "\"other\""),
            raw.replace("\"content\":", "\"refusal\":\"fixture\",\"content\":"),
            raw.replace("\"content\":", "\"tool_calls\":[],\"content\":"),
            raw.replace("\"choices\":[", "\"choices\":[{},"),
            raw.replace("\"model\":", "\"model\":null,\"model\":"),
            raw.replace("parcial", """parcial\",\"result\":\"parcial"""),
            raw.replace("parcial", """parcial\",\"feedback\":\"fixture"""),
            raw.replace("parcial", """\ud800"""),
            raw.dropLast(1), raw + " trailing",
            raw.dropLast(1) + ",\"aux\":" + "[".repeat(12) + "0" + "]".repeat(12) + "}",
            raw.dropLast(1) + ",\"aux\":{" + (0..64).joinToString(",") { "\"$it\":0" } + "}}"
        )
        bad.forEachIndexed { i, fixture -> check(use(fixture) == invalid) { "fixture $i" } }
        check(decode(raw.toByteArray() + 0xff.toByte()) == invalid)
        val atLimit = raw.padEnd(AssessmentWire.MAX_RESPONSE_BYTES)
        check(use(atLimit) == AssessmentContract.Result.Academic(AssessmentContract.Verdict.PARTIAL))
        check(use(atLimit + " ") == invalid)
    }
}
