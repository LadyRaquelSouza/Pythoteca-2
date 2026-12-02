package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process lifetime service. No Activity references, no UI-owned cancellation.
 * Only one operation in flight; callers observe the current state after reattachment.
 * Production navigation is not connected yet.
 */
internal class ReviewWorker private constructor(private val store: ReviewCheckpointStore) {
    data class State(
        val busy: Boolean = false,
        val view: ReviewCoordinator.View? = null,
        val outcome: ReviewCoordinator.Outcome? = null,
        val error: Boolean = false
    )
    private val executor = Executors.newSingleThreadExecutor()
    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var coordinator: ReviewCoordinator? = null // worker thread only
    private val gate = Any()

    private fun enqueue(operation: () -> State): Boolean = synchronized(gate) {
        if (mutableState.value.busy) return@synchronized false
        val before = mutableState.value
        mutableState.value = before.copy(busy = true, outcome = null, error = false)
        executor.execute {
            val next = try { operation() } catch (_: Exception) {
                coordinator = null
                State(view = before.view, error = true)
            }
            synchronized(gate) { mutableState.value = next }
        }
        true
    }

    private fun snapshot(items: List<ReviewBank.Activity>) = items.map { a ->
        ReviewBank.Activity(a.id(), a.title(), java.util.List.copyOf(a.modules()),
            java.util.List.copyOf(a.disciplines()), a.primaryDiscipline(),
            java.util.List.copyOf(a.objectives()), a.family(), a.difficulty(), a.format(),
            a.prompt(), java.util.List.copyOf(a.hints()), a.solution(), a.explanation(),
            a.estimatedMinutes(), java.util.List.copyOf(a.options()), a.answer())
    }

    fun start(revision: String, items: List<ReviewBank.Activity>, purpose: ReviewSession.Purpose): Boolean {
        require(items.size in 1..50)
        val copy = snapshot(items)
        return enqueue {
            val next = ReviewCoordinator.start(store, revision, copy, purpose)
            coordinator = next
            State(view = next.view())
        }
    }

    fun resume(revision: String, items: List<ReviewBank.Activity>): Boolean {
        require(items.size in 1..50)
        val copy = snapshot(items)
        return enqueue {
            coordinator = ReviewCoordinator.resume(store, revision, copy)
            State(view = coordinator?.view())
        }
    }

    /** Stale UI actions must not target a different session or question. */
    fun apply(expected: ReviewCoordinator.View, action: ReviewCoordinator.Action): Boolean = enqueue {
        val current = coordinator
        if (current == null || current.view() != expected) {
            State(view = current?.view(), outcome = ReviewCoordinator.Outcome.REJECTED,
                error = current == null)
        } else {
            val outcome = current.apply(action)
            State(view = current.view(), outcome = outcome)
        }
    }

    companion object {
        @Volatile private var instance: ReviewWorker? = null
        fun get(context: Context): ReviewWorker = synchronized(this) {
            instance ?: ReviewWorker(ReviewCheckpointStore(context.applicationContext)).also { instance = it }
        }
        /** Isolated test slot; never use the production checkpoint for probes. */
        fun isolated(store: ReviewCheckpointStore): ReviewWorker = ReviewWorker(store)
    }
    /** Test-only lifecycle; production singleton is never shut down by an Activity. */
    internal fun closeIsolated() {
        synchronized(gate) {
            check(this !== instance && !mutableState.value.busy)
            executor.shutdown()
        }
    }
}
