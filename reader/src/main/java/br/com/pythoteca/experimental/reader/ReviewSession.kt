package br.com.pythoteca.experimental.reader

/** Candidate runtime domain, independent of publication transport and UI.
 * Editorial v1 quiz -> SINGLE_CHOICE, text -> TEXT. Future formats need explicit decoding.
 */
internal object ReviewSession {
    enum class Format { SINGLE_CHOICE, MULTIPLE_CHOICE, TRUE_FALSE, TEXT, CODE }
    enum class Capability { PORTUGOL_STUDIO, JAVA8, JAVA8_SWING, PYTHON }
    enum class Purpose { RECOVERY, DIAGNOSTIC }
    data class Activity(
        val id: String,
        val modules: Set<String>,
        val disciplines: Set<String>,
        val primaryDiscipline: String,
        val family: String,
        val difficulty: Int,
        val format: Format,
        val capability: Capability? = null
    ) {
        init {
            require(id.matches(Regex("rev-[0-9]{4,12}")))
            require(modules.isNotEmpty() && modules.all { it.matches(Regex("aula[0-9]{2,8}")) })
            require(disciplines.isNotEmpty() && primaryDiscipline in disciplines)
            require(family.matches(Regex("[a-z0-9-]{1,128}")) && difficulty in 1..3)
            require((format == Format.CODE) == (capability != null))
        }
    }
    data class Request(
        val purpose: Purpose = Purpose.RECOVERY,
        val discipline: String? = null,
        val formats: Set<Format> = Format.entries.toSet(),
        val limit: Int = 6
    ) {
        init { require(limit in 1..50 && formats.isNotEmpty()) }
    }
    /** Known modules are explicit input; never infer intermediate lessons from position.
     * All prerequisites must belong to current authenticated catalog. Executable activities
     * require a validated capability; an empty set is the production-safe default.
     */
    fun select(
        bank: List<Activity>,
        availableModules: Set<String>,
        knownModules: Set<String>,
        request: Request,
        capabilities: Set<Capability> = emptySet()
    ): List<Activity> {
        require(bank.map { it.id }.toSet().size == bank.size)
        val candidates = bank.filter {
            availableModules.containsAll(it.modules) &&
                (request.purpose == Purpose.DIAGNOSTIC || knownModules.containsAll(it.modules)) &&
                (request.discipline == null || it.primaryDiscipline == request.discipline) &&
                it.format in request.formats &&
                (it.capability == null || it.capability in capabilities)
        }.sortedBy { it.id }.toMutableList()
        val selected = mutableListOf<Activity>()
        // Deterministic baseline: prefer unused families, then least represented format
        // and primary discipline. No adaptive scores or inferred mastery yet.
        while (candidates.isNotEmpty() && selected.size < request.limit) {
            val families = selected.map { it.family }.toSet()
            val next = candidates.minWithOrNull(compareBy<Activity>(
                { if (it.family in families) 1 else 0 },
                { a -> selected.count { it.format == a.format } },
                { a -> selected.count { it.primaryDiscipline == a.primaryDiscipline } },
                { it.id }
            )) ?: break
            selected.add(next)
            candidates.remove(next)
        }
        return selected.toList()
    }
}
