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
internal class ReviewWorker private constructor(private val store: ReviewCheckpointStore, private val beforeOperation: () -> Unit = {}) {
    data class State(
        val busy: Boolean = false,
        val view: ReviewCoordinator.View? = null,
        val outcome: ReviewCoordinator.Outcome? = null,
        val error: Boolean = false,
        val generation: Long = 0,
        val workerId: String = ""
    )
    private val executor = Executors.newSingleThreadExecutor()
    private val workerId = java.util.UUID.randomUUID().toString()
    private val mutableState = MutableStateFlow(State(workerId = workerId))
    private var closed = false
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var coordinator: ReviewCoordinator? = null // worker thread only
    private val gate = Any()

    private fun enqueue(expected: State? = null, operation: () -> State): Boolean = synchronized(gate) {
        val before = mutableState.value
        if (closed || before.busy || before.generation == Long.MAX_VALUE) return@synchronized false
        if (expected != null && (expected.busy || expected != before)) return@synchronized false
        mutableState.value = before.copy(busy = true, outcome = null, error = false)
        executor.execute {
            val next = try { beforeOperation(); operation() } catch (_: Exception) {
                coordinator = null
                State(view = before.view, error = true)
            }
            synchronized(gate) { mutableState.value = next.copy(generation = before.generation + 1, workerId = workerId) }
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
    fun apply(expected: State, action: ReviewCoordinator.Action): Boolean = enqueue(expected) {
        val current = coordinator
        if (current == null || current.view() != expected.view) {
            State(view = current?.view(), outcome = ReviewCoordinator.Outcome.REJECTED,
                error = current == null)
        } else {
            val outcome = current.apply(action)
            State(view = current.view(), outcome = outcome)
        }
    }

    /** Explicitly archive a completed session, then expose the empty active slot. */
    fun archive(expected: State): Boolean = enqueue(expected) {
        val current = coordinator
        if (current == null || current.view() != expected.view) {
            State(view = current?.view(), outcome = ReviewCoordinator.Outcome.REJECTED,
                error = current == null)
        } else {
            val outcome = current.archive()
            if (outcome == ReviewCoordinator.Outcome.SAVED) {
                coordinator = null
                State(outcome = outcome)
            } else State(view = current.view(), outcome = outcome)
        }
    }

    companion object {
        @Volatile private var instance: ReviewWorker? = null
        fun get(context: Context): ReviewWorker = synchronized(this) {
            instance ?: ReviewWorker(ReviewCheckpointStore(context.applicationContext)).also { instance = it }
        }
        /** Isolated test slot; never use the production checkpoint for probes. */
        fun isolated(store: ReviewCheckpointStore, beforeOperation: () -> Unit = {}): ReviewWorker =
            ReviewWorker(store, beforeOperation)
    }
    /** Test-only lifecycle; production singleton is never shut down by an Activity. */
    internal fun closeIsolated() {
        synchronized(gate) {
            check(this !== instance && !mutableState.value.busy)
            closed = true
            executor.shutdown()
        }
    }
}
