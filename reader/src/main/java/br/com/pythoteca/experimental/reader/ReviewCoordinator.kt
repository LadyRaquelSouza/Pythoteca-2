package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.util.UUID

/** Synchronous worker-confined coordinator. No mutable controller escapes.
 * Caller supplies verified content and its immutable publication revision.
 * Use one serialized worker; the store detects competing writers.
 */
internal class ReviewCoordinator private constructor(
    private val store: ReviewCheckpointStore,
    selected: List<ReviewBank.Activity>,
    initial: ReviewCheckpointCodec.Saved
) {
    private val items = selected.map { a -> ReviewBank.Activity(
        a.id(), a.title(), a.modules().toList(), a.disciplines().toList(),
        a.primaryDiscipline(), a.objectives().toList(), a.family(), a.difficulty(),
        a.format(), a.prompt(), a.hints().toList(), a.solution(), a.explanation(),
        a.estimatedMinutes(), a.options().toList(), a.answer()
    ) }
    private var saved = initial
    private var controller = ReviewController.restore(items, initial.checkpoint)
    private var uncertain = false

    data class View(
        val sessionId: String, val purpose: ReviewSession.Purpose, val position: Int,
        val question: ReviewController.Question, val response: ReviewController.Response,
        val hints: List<String>, val solution: String?, val feedback: String?,
        val summary: ReviewController.Summary, val finished: Boolean, val requiresReload: Boolean
    )
    enum class Outcome { SAVED, REJECTED, RELOAD_REQUIRED, ARCHIVE_FULL }
    sealed interface Action {
        data class Move(val index: Int): Action
        data class Draft(val value: String): Action
        data object Hint: Action
        data object Solution: Action
        data object Submit: Action
        data object Retry: Action
        data object SelfReview: Action
        data object Finish: Action
    }

    fun view(): View = View(saved.sessionId, controller.purpose, controller.position,
        controller.question(), controller.response(), controller.revealedHints(),
        controller.revealedSolution(), controller.feedback(), controller.summary(),
        controller.finished, uncertain)

    /** Apply to an isolated candidate; publish only after durable readback. */
    fun apply(action: Action): Outcome {
        if (uncertain) return Outcome.RELOAD_REQUIRED
        val candidate = ReviewController.restore(items, saved.checkpoint)
        val accepted = when (action) {
            is Action.Move -> candidate.move(action.index)
            is Action.Draft -> candidate.draft(action.value)
            Action.Hint -> candidate.nextHint() != null
            Action.Solution -> candidate.revealSolution() != null
            Action.Submit -> candidate.submit()
            Action.Retry -> candidate.retry()
            Action.SelfReview -> candidate.selfReview()
            Action.Finish -> if (candidate.finished) false else { candidate.finish(); true }
        }
        if (!accepted) return Outcome.REJECTED
        val next = saved.copy(checkpoint = candidate.checkpoint(),
            finishedAt = if (action == Action.Finish && saved.createdAt > 0)
                maxOf(saved.createdAt, System.currentTimeMillis()) else saved.finishedAt)
        // A failed write or readback can be ambiguous: stop all further mutations.
        val committed = try { store.save(saved, next) } catch (_: Exception) { false }
        if (!committed) {
            uncertain = true
            return Outcome.RELOAD_REQUIRED
        }
        saved = next
        controller = candidate
        return Outcome.SAVED
    }

    fun archive(): Outcome {
        if (uncertain) return Outcome.RELOAD_REQUIRED
        if (!controller.finished) return Outcome.REJECTED
        val committed = try { store.archive(saved) }
            catch (_: ReviewCheckpointStore.ArchiveFull) { return Outcome.ARCHIVE_FULL }
            catch (_: Exception) { false }
        if (!committed) {
            uncertain = true
            return Outcome.RELOAD_REQUIRED
        }
        // This instance is no longer the active session.
        uncertain = true
        return Outcome.SAVED
    }

    companion object {
        fun start(store: ReviewCheckpointStore, revision: String,
                  selected: List<ReviewBank.Activity>, purpose: ReviewSession.Purpose): ReviewCoordinator {
            val initial = ReviewCheckpointCodec.Saved(UUID.randomUUID().toString(), revision,
                selected.map { it.id() }, ReviewController(selected, purpose).checkpoint(),
                createdAt = System.currentTimeMillis().coerceAtLeast(1L))
            val coordinator = ReviewCoordinator(store, selected, initial)
            check(store.save(null, initial)) { "Review slot occupied or write unconfirmed" }
            return coordinator
        }
        fun resume(store: ReviewCheckpointStore, revision: String,
                   selected: List<ReviewBank.Activity>): ReviewCoordinator? {
            val saved = store.load() ?: return null
            require(saved.publicationRevision == revision && saved.activityIds == selected.map { it.id() })
            return ReviewCoordinator(store, selected, saved)
        }
    }
}
