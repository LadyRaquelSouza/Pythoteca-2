package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.catalog.ReviewBank

/** In-memory, UI-thread confined session. Caller must supply validated selected activities.
 * No persistence, mastery inference, execution or publication authentication.
 */
internal class ReviewController(
    selected: List<ReviewBank.Activity>,
    val purpose: ReviewSession.Purpose
) {
    enum class Result { UNANSWERED, CORRECT, INCORRECT, SELF_REVIEWED }
    data class Response(
        val draft: String = "",
        val result: Result = Result.UNANSWERED,
        val hintsShown: Int = 0,
        val solutionSeen: Boolean = false
    )
    data class Summary(
        val total: Int, val unanswered: Int, val correct: Int, val incorrect: Int,
        val selfReviewed: Int, val assisted: Int
    )
    data class Question(
        val id: String, val title: String, val prompt: String,
        val format: String, val options: List<ReviewBank.Option>, val hintCount: Int
    )
    private val items = selected.map { it.copyForSession() }
    private val responses = MutableList(items.size) { Response() }
    var position = 0
        private set
    var finished = false
        private set
    val size: Int get() = items.size
    init {
        require(items.size in 1..50 && items.map { it.id() }.toSet().size == items.size)
        items.forEach {
            require(it.id().matches(Regex("rev-[0-9]{4,12}")))
            require(it.format() in setOf("quiz","text"))
            if (it.format() == "quiz") {
                val ids = it.options().map { o -> o.id() }
                require(ids.size in 2..16 && ids.toSet().size == ids.size && it.answer() in ids)
            } else require(it.options().isEmpty() && it.answer() == null)
        }
    }
    fun question(): Question = items[position].let {
        Question(it.id(),it.title(),it.prompt(),it.format(),it.options().toList(),it.hints().size)
    }
    fun response(): Response = responses[position]
    fun move(index: Int): Boolean {
        if (finished || index !in items.indices) return false
        position = index
        return true
    }
    fun draft(value: String): Boolean {
        val item = items[position]
        val old = response()
        if (finished || old.result != Result.UNANSWERED || value.length > 65536) return false
        if (item.format() == "quiz" && value.isNotEmpty() && item.options().none { it.id() == value }) return false
        responses[position] = old.copy(draft = value)
        return true
    }
    fun nextHint(): String? {
        val old = response()
        if (finished || old.hintsShown >= items[position].hints().size) return null
        responses[position] = old.copy(hintsShown = old.hintsShown + 1)
        return items[position].hints()[old.hintsShown]
    }
    fun revealedHints(): List<String> = items[position].hints().take(response().hintsShown)
    /** Explicit reveal: record assistance even if the answer has already been confirmed. */
    fun revealSolution(): String? {
        if (finished) return null
        responses[position] = response().copy(solutionSeen = true)
        return items[position].solution()
    }
    fun revealedSolution(): String? = if (response().solutionSeen) items[position].solution() else null
    fun submit(): Boolean {
        val old = response()
        if (finished || old.result != Result.UNANSWERED || old.draft.isBlank()) return false
        val item = items[position]
        if (item.format() != "quiz") return false
        responses[position] = old.copy(result = if (old.draft == item.answer()) Result.CORRECT else Result.INCORRECT)
        return true
    }
    /** A text answer is self-reviewed, never automatically marked correct. */
    fun selfReview(): Boolean {
        val old = response()
        if (finished || items[position].format() != "text" || old.result != Result.UNANSWERED ||
            old.draft.isBlank() || !old.solutionSeen) return false
        responses[position] = old.copy(result = Result.SELF_REVIEWED)
        return true
    }
    fun feedback(): String? = if (response().result == Result.UNANSWERED) null else items[position].explanation()
    fun summary(): Summary = Summary(size,
        responses.count { it.result == Result.UNANSWERED },
        responses.count { it.result == Result.CORRECT },
        responses.count { it.result == Result.INCORRECT },
        responses.count { it.result == Result.SELF_REVIEWED },
        responses.count { it.hintsShown > 0 || it.solutionSeen })
    /** Explicit finish allows skipped activities; freezes all answers. */
    fun finish(): Summary {
        finished = true
        return summary()
    }
    private fun ReviewBank.Activity.copyForSession() = ReviewBank.Activity(
        id(), title(), java.util.List.copyOf(modules()), java.util.List.copyOf(disciplines()),
        primaryDiscipline(), java.util.List.copyOf(objectives()), family(), difficulty(), format(),
        prompt(), java.util.List.copyOf(hints()), solution(), explanation(), estimatedMinutes(),
        java.util.List.copyOf(options()), answer()
    )
}
