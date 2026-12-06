package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.assessment.AssessmentContract as A

internal object AssessmentContractCheck {
    fun run() {
        val scope = A.Scope("java", A.Mode.CONTEXTUAL)
        val first = A.Model("a", "synthetic", "v1", scope, true, true, true,
            A.Price.VERIFIED_FREE, A.Availability.AVAILABLE)
        val second = first.copy(id = "b")
        val denied = listOf(first.copy(approved = false), first.copy(consented = false),
            first.copy(credentialReady = false), first.copy(price = A.Price.PAID),
            first.copy(price = A.Price.UNKNOWN), first.copy(availability = A.Availability.QUOTA_EXHAUSTED),
            first.copy(availability = A.Availability.COOLDOWN),
            first.copy(availability = A.Availability.UNKNOWN),
            first.copy(scope = A.Scope("portugol", A.Mode.CONTEXTUAL)))
        for (candidate in denied) check(A.select(listOf(candidate, second), scope) == second)
        check(A.select(listOf(first, second), scope) == first)
        check(A.select(listOf(first, second), scope, setOf("a")) == second)
        check(A.select(listOf(first, second), scope, setOf("a", "b")) == null)
        check(runCatching { A.select(listOf(first, first), scope) }.isFailure)
        val request = A.AcademicRequest("Pergunta", "Critério", "Resposta sintética")
        check(!request.toString().contains("Resposta"))
        check(runCatching { A.AcademicRequest("P", "C", " ") }.isFailure)
        check(runCatching { A.AcademicRequest("P", "C", "x".repeat(16385)) }.isFailure)
        for (verdict in A.Verdict.entries) {
            val result = A.Result.Academic(verdict)
            check(A.simulated(result).evaluate(request) == result && !A.mayAlternate(result))
        }
        for (failure in A.Failure.entries) {
            val result = A.Result.Technical(failure)
            check(A.simulated(result).evaluate(request) == result)
            check(A.mayAlternate(result) == (failure in setOf(A.Failure.QUOTA_EXHAUSTED, A.Failure.UNAVAILABLE)))
        }
        AssessmentUsageCheck.run()
        AssessmentRouteCheck.run()
        AssessmentWireCheck.run()
        AssessmentExchangeCheck.run()
        AssessmentBodyCheck.run()
        AssessmentBindingCheck.run()
        println("ASSESSMENT_CONTRACT_OK")
    }
}
