package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A
import br.com.pythoteca.experimental.reader.assessment.AssessmentWire as W

internal object AssessmentWireCheck {
    fun run() {
        fun decode(s: String) = W.decodeResponse(s.toByteArray(Charsets.UTF_8))
        val invalid = A.Result.Technical(A.Failure.INVALID_RESPONSE)
        for ((label, verdict) in listOf("correta" to A.Verdict.CORRECT,
            "parcial" to A.Verdict.PARTIAL, "incorreta" to A.Verdict.INCORRECT,
            "inconclusiva" to A.Verdict.INCONCLUSIVE)) {
            check(decode("{\"result\":\"$label\"}") == A.Result.Academic(verdict))
        }
        check(decode(""" { "feedback": "texto \uD83D\uDE00", "result": "correta" } """) ==
            A.Result.Academic(A.Verdict.CORRECT))
        val rejected = listOf("", "{}", "[]", "null",
            """{"result":"correct"}""", """{"result":"QUOTA_EXHAUSTED"}""",
            """{"result":"correta","result":"incorreta"}""",
            """{"result":"correta","\u0072esult":"correta"}""",
            """{"result":"correta","action":"unlock"}""",
            """{"result":true}""", """{"result":null}""", """{"result":1}""",
            """{"result":["correta"]}""", """{"result":{"value":"correta"}}""",
            """{"result":"correta","feedback":null}""",
            """{"result":"correta",}""", """{"result":"correta"} extra""",
            """{"result":"correta","feedback":"\u0000"}""",
            """{"result":"correta","feedback":"\uD800"}""",
            """{"result":"correta","feedback":"\uDC00"}""",
            """{"result":"correta","feedback":"\u+123"}""",
            """{"result":"correta","feedback":"\x00"}""",
            "{\"result\":\"correta\",\"feedback\":\""+ "x".repeat(4097) +"\"}",
            "\uFEFF{\"result\":\"correta\"}")
        for ((index, s) in rejected.withIndex()) check(decode(s) == invalid) { "Invalid wire fixture accepted: $index" }
        check(W.decodeResponse(byteArrayOf(0xc0.toByte(), 0xaf.toByte())) == invalid)
        check(W.decodeResponse(ByteArray(W.MAX_RESPONSE_BYTES + 1)) == invalid)
        check(decode("{\"result\":\"correta\",\"feedback\":\""+ "x".repeat(4096) +"\"}") ==
            A.Result.Academic(A.Verdict.CORRECT))
        check(decode("""{"result":"correta","feedback":"\\u0000"}""") == A.Result.Academic(A.Verdict.CORRECT))
        val request = A.AcademicRequest("P", "C", "linha\n\"aspas\"\\", "ação 😀")
        val json = W.encodeRequest(request).toString(Charsets.UTF_8)
        check(json == "{\"prompt\":\"P\",\"criteria\":\"C\",\"response\":\"linha\\n\\\"aspas\\\"\\\\\",\"context\":\"ação 😀\"}")
        check(runCatching { W.encodeRequest(request.copy(response = "\u0000")) }.isFailure)
        check(runCatching { W.encodeRequest(request.copy(response = "\uD800")) }.isFailure)
        val large = "\u0001".repeat(16384)
        check(runCatching { W.encodeRequest(A.AcademicRequest(large, large, large, large)) }.isFailure)
        println("ASSESSMENT_WIRE_OK")
    }
}
