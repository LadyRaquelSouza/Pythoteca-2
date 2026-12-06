package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidence
import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding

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
        val solutionSeen: Boolean = false,
        val priorErrors: List<FailedAttempt> = emptyList(),
        val assessmentEvidence: AssessmentEvidence? = null
    )
    data class FailedAttempt(val optionId: String, val hintsShown: Int, val solutionSeen: Boolean)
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
        Question(it.id(),it.title(),it.prompt(),it.format(),it.options().toList(),if (canConsult()) it.hints().size else 0)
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
        if (finished || old.result != Result.UNANSWERED || old.assessmentEvidence != null || value.length > 65536) return false
        if (item.format() == "quiz" && value.isNotEmpty() && item.options().none { it.id() == value }) return false
        responses[position] = old.copy(draft = value)
        return true
    }
    fun nextHint(): String? {
        val old = response()
        if (finished || !canConsult() || old.hintsShown >= items[position].hints().size) return null
        responses[position] = old.copy(hintsShown = old.hintsShown + 1)
        return items[position].hints()[old.hintsShown]
    }
    // Editorial v1 has no verified non-revealing hint classification.
    fun canConsult(): Boolean = response().result == Result.CORRECT
    fun revealedHints(): List<String> = if (canConsult()) items[position].hints().take(response().hintsShown) else emptyList()
    /** Presentation policy: only a confirmed objective correct answer unlocks reference. */
    fun revealSolution(): String? {
        if (finished || !canConsult()) return null
        responses[position] = response().copy(solutionSeen = true)
        return items[position].solution()
    }
    fun revealedSolution(): String? = if (canConsult() && response().solutionSeen) items[position].solution() else null
    /** Preserve the previous confirmed error before clearing the editable draft.
     * The existing session/activity identity plus ordinal identifies each attempt.
     * No elimination hints or automatic repeat after a correct answer.
     */
    fun retry(): Boolean {
        val old = response()
        if (finished || old.result != Result.INCORRECT || old.priorErrors.size >= MAX_PRIOR_ERRORS) return false
        responses[position] = Response(priorErrors = java.util.List.copyOf(old.priorErrors +
            FailedAttempt(old.draft,old.hintsShown,old.solutionSeen)))
        return true
    }
    fun submit(): Boolean {
        val old = response()
        if (finished || old.result != Result.UNANSWERED || old.draft.isBlank()) return false
        val item = items[position]
        if (item.format() != "quiz") return false
        responses[position] = old.copy(result = if (old.draft == item.answer()) Result.CORRECT else Result.INCORRECT)
        return true
    }
    /** Legacy SELF_REVIEWED remains decodable; new unverified judgments are disabled. */
    fun selfReview(): Boolean = false
    fun feedback(): String? = if (canConsult()) items[position].explanation() else null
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
    /** Versioned checkpoint; content identity covers every field, in order. */
    data class Checkpoint(
        val version: Int, val contentDigest: String, val purpose: ReviewSession.Purpose,
        val position: Int, val finished: Boolean, val responses: List<Response>,
        val activityDigests: List<String> = emptyList()
    )
    private fun contentDigest(): String = digestActivities(items)
    private val activityDigests by lazy { java.util.List.copyOf(items.map { activityDigest(it) }) }
    fun checkpoint(): Checkpoint = Checkpoint(1, contentDigest(), purpose, position, finished, responses.toList(), activityDigests)
    companion object {
        const val MAX_PRIOR_ERRORS = 31
        /** Exact field identity under canonical runtime v1 encoding; not semantic equivalence. */
        fun activityDigest(item: ReviewBank.Activity): String = digestActivities(listOf(item))
        private fun digestActivities(items: List<ReviewBank.Activity>): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val stream = java.io.DataOutputStream(java.security.DigestOutputStream(object : java.io.OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray, off: Int, len: Int) {}
            }, digest))
            fun field(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                stream.writeInt(bytes.size)
                stream.write(bytes)
            }
            fun fields(values: List<String>) { stream.writeInt(values.size); values.forEach { field(it) } }
            stream.writeInt(1)
            stream.writeInt(items.size)
            items.forEach {
                field(it.id()); field(it.title()); fields(it.modules()); fields(it.disciplines())
                field(it.primaryDiscipline()); fields(it.objectives()); field(it.family())
                stream.writeInt(it.difficulty()); field(it.format()); field(it.prompt())
                fields(it.hints()); field(it.solution()); field(it.explanation())
                stream.writeInt(it.estimatedMinutes()); stream.writeInt(it.options().size)
                it.options().forEach { option -> field(option.id()); field(option.text()) }
                stream.writeBoolean(it.answer() != null)
                it.answer()?.let { answer -> field(answer) }
            }
            stream.flush()
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        /** Caller supplies the original verified content. Never restore against changed questions. */
        fun restore(selected: List<ReviewBank.Activity>, saved: Checkpoint): ReviewController {
            val result = ReviewController(selected, saved.purpose)
            require(saved.version == 1 && saved.contentDigest == result.contentDigest())
            require(saved.position in result.items.indices && saved.responses.size == result.size)
            require(saved.activityDigests.isEmpty() || saved.activityDigests == result.activityDigests)
            val copy = saved.responses.toList()
            copy.forEachIndexed { index, response ->
                val item = result.items[index]
                require(response.draft.length <= 65536 && response.hintsShown in 0..item.hints().size)
                require(response.priorErrors.size <= MAX_PRIOR_ERRORS)
                require(response.priorErrors.all { attempt ->
                    item.format() == "quiz" && attempt.optionId != item.answer() &&
                        item.options().any { it.id() == attempt.optionId } &&
                        attempt.hintsShown in 0..item.hints().size
                })
                response.assessmentEvidence?.let { e ->
                    require(item.format() == "text" && response.result == Result.UNANSWERED &&
                        response.hintsShown == 0 && !response.solutionSeen && response.priorErrors.isEmpty())
                    require(saved.activityDigests.size == result.size &&
                        AssessmentBinding.responseDigest(response.draft) == e.responseDigest)
                }
                if (item.format() == "quiz") {
                    require(response.draft.isEmpty() || item.options().any { it.id() == response.draft })
                    require(when (response.result) {
                        Result.UNANSWERED -> true
                        Result.CORRECT -> response.draft == item.answer()
                        Result.INCORRECT -> response.draft.isNotEmpty() && response.draft != item.answer()
                        Result.SELF_REVIEWED -> false
                    })
                } else {
                    require(response.result == Result.UNANSWERED ||
                        (response.result == Result.SELF_REVIEWED && response.draft.isNotBlank() && response.solutionSeen))
                }
            }
            copy.forEachIndexed { index, response -> result.responses[index] = response.copy(priorErrors = java.util.List.copyOf(response.priorErrors)) }
            result.position = saved.position
            result.finished = saved.finished
            return result
        }
    }
    private fun ReviewBank.Activity.copyForSession() = ReviewBank.Activity(
        id(), title(), java.util.List.copyOf(modules()), java.util.List.copyOf(disciplines()),
        primaryDiscipline(), java.util.List.copyOf(objectives()), family(), difficulty(), format(),
        prompt(), java.util.List.copyOf(hints()), solution(), explanation(), estimatedMinutes(),
        java.util.List.copyOf(options()), answer()
    )
}
