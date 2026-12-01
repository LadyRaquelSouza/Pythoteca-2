package br.com.pythoteca.experimental.reader

/** Editorial plan v1, transcribed from Library docs/editorial/percurso-guiado.md (28 Nov 2026).
 * No lesson content, titles from unverified metadata, or separate progress store.
 */
internal object GuidedTrail {
    data class Stage(val title: String, val ids: List<String>)
    val stages = listOf(
        Stage("Fundamentos e ambiente", ids(101,401,402,201,501,601)),
        Stage("Componentes, valores e estruturas", ids(102,103,202,203,602,603,502)),
        Stage("Execução, decisões e relações", ids(104,105,106,204,205,604,605,403)),
        Stage("Representação e transição para Java", ids(107,108,109,301,302,303,503)),
        Stage("Interfaces, regras e dados relacionais", ids(304,305,306,307,606,607,608)),
        Stage("Aplicações e documentos estruturados", ids(308,309,504,609,610,505)),
        Stage("Integração e síntese", ids(310,311,611,612))
    )
    private fun ids(vararg values: Int) = values.map { "aula$it" }
    val orderedIds = stages.flatMap { it.ids }
    enum class State { COMPLETE, PENDING, UNKNOWN, UNAVAILABLE }
    data class Entry(val id: String, val state: State)
    data class Plan(val entries: List<Entry>) {
        val completed = entries.count { it.state == State.COMPLETE }
        val next = entries.firstOrNull { it.state != State.COMPLETE }
        val finished = entries.isNotEmpty() && next == null
    }
    /** Unknown and missing entries never count as complete or get silently skipped. */
    fun plan(available: Set<String>, completion: Map<String, Boolean>): Plan =
        Plan(orderedIds.map { id ->
            Entry(id, when {
                id !in available -> State.UNAVAILABLE
                completion[id] == true -> State.COMPLETE
                completion[id] == false -> State.PENDING
                else -> State.UNKNOWN
            })
        })
}
