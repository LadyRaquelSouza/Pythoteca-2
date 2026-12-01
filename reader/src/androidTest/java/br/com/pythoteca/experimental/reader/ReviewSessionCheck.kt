package br.com.pythoteca.experimental.reader

internal object ReviewSessionCheck {
    fun run() {
        fun item(id: Int, modules: Set<String>, discipline: String, family: String,
                 format: ReviewSession.Format = ReviewSession.Format.TEXT,
                 capability: ReviewSession.Capability? = null,
                 disciplines: Set<String> = setOf(discipline)) =
            ReviewSession.Activity("rev-" + id.toString().padStart(4, '0'), modules,
                disciplines, discipline, family, 2, format, capability)
        val a = item(1, setOf("aula101"), "arquitetura", "fundamentos")
        val b = item(2, setOf("aula101"), "arquitetura", "fundamentos")
        val c = item(3, setOf("aula201"), "portugol", "algoritmos", ReviewSession.Format.SINGLE_CHOICE)
        val d = item(4, setOf("aula101", "aula201"), "arquitetura", "integracao",
            disciplines = setOf("arquitetura", "portugol"))
        val e = item(5, setOf("aula201"), "portugol", "programa", ReviewSession.Format.CODE,
            ReviewSession.Capability.PORTUGOL_STUDIO)
        val f = item(6, setOf("aula301"), "java", "java", ReviewSession.Format.CODE,
            ReviewSession.Capability.JAVA8)
        val g = item(7, setOf("aula301"), "java", "interface", ReviewSession.Format.CODE,
            ReviewSession.Capability.JAVA8_SWING)
        val h = item(8, setOf("aula999"), "python", "python", ReviewSession.Format.CODE,
            ReviewSession.Capability.PYTHON)
        val bank = listOf(a,b,c,d,e,f,g,h)
        val available = setOf("aula101","aula201","aula301")
        val request = ReviewSession.Request()
        check(ReviewSession.select(bank, available, emptySet(), request).isEmpty())
        check(ReviewSession.select(bank, available, setOf("aula101"), request) == listOf(a,b))
        val known = setOf("aula101","aula201","aula301","aula999")
        val selected = ReviewSession.select(bank, available, known, request)
        check(selected == listOf(a,c,d,b))
        check(ReviewSession.select(bank.reversed(), available, known, request) == selected)
        check(ReviewSession.select(bank, available, known, request.copy(limit=2)) == listOf(a,c))
        check(ReviewSession.select(bank, available, known, request.copy(discipline="arquitetura")).toSet() == setOf(a,b,d))
        check(ReviewSession.select(bank, available, known, request.copy(formats=setOf(ReviewSession.Format.SINGLE_CHOICE))) == listOf(c))
        check(ReviewSession.select(bank, available, emptySet(), request.copy(purpose=ReviewSession.Purpose.DIAGNOSTIC)) == selected)
        val code = request.copy(formats=setOf(ReviewSession.Format.CODE))
        check(ReviewSession.select(bank, available, known, code).isEmpty())
        check(ReviewSession.select(bank, available, known, code, setOf(ReviewSession.Capability.JAVA8)) == listOf(f))
        check(ReviewSession.select(bank, available, known, code, ReviewSession.Capability.entries.toSet()).toSet() == setOf(e,f,g))
        check(runCatching { ReviewSession.select(bank + a, available, known, request) }.isFailure)
        check(runCatching { request.copy(limit=0) }.isFailure)
        check(runCatching { request.copy(formats=emptySet()) }.isFailure)
        check(runCatching { e.copy(capability=null) }.isFailure)
        check(runCatching { a.copy(capability=ReviewSession.Capability.PYTHON) }.isFailure)
        check(runCatching { a.copy(modules=emptySet()) }.isFailure)
        android.util.Log.i("PythotecaProbe", "REVIEW_SESSION_CONTRACT_OK")
    }
}
