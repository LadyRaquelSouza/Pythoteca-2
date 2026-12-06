package br.com.pythoteca.experimental.reader

import android.content.Context
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-owned service; no Activity references. Exactly one accepted operation
 * in flight. Callers must retain unsaved input until acknowledged.
 */
internal class ReviewNumericWorker private constructor(
    store: ReviewNumericStore, private val beforeOperation: () -> Unit = {}
) {
    data class State(
        val workerId: String,
        val generation: Long = 0,
        val busy: Boolean = false,
        val view: ReviewNumericCoordinator.View? = null,
        val outcome: ReviewNumericCoordinator.Outcome? = null,
        val error: Boolean = false,
        val recommendation: ReviewNumericAdaptive.Recommendation? = null,
        val solvedIds: List<String>? = null,
        val consultation: ReviewNumericCoordinator.Consultation? = null
    )
    private val workerId = UUID.randomUUID().toString()
    private val coordinator = ReviewNumericCoordinator(store)
    private val executor = Executors.newSingleThreadExecutor()
    private val gate = Any()
    private var closed = false
    private val mutableState = MutableStateFlow(State(workerId))
    val state: StateFlow<State> = mutableState.asStateFlow()

    private fun enqueue(expected: State, operation: () -> State): Boolean = synchronized(gate) {
        val before = mutableState.value
        if (closed || before.busy || before.generation == Long.MAX_VALUE ||
            expected != before) return@synchronized false
        mutableState.value = before.copy(busy=true,outcome=null,error=false,
            recommendation=null,solvedIds=null,consultation=null)
        try {
            executor.execute {
                val result = try {
                    beforeOperation()
                    operation()
                } catch (_: Exception) {
                    State(workerId,view=before.view?.copy(requiresReload=true),
                        outcome=ReviewNumericCoordinator.Outcome.RELOAD_REQUIRED,error=true)
                }
                synchronized(gate) {
                    mutableState.value = result.copy(workerId=workerId,
                        generation=before.generation+1,busy=false)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            mutableState.value = before
            return@synchronized false
        }
        true
    }

    fun reload(expected: State): Boolean = enqueue(expected) {
        val outcome = coordinator.reload()
        State(workerId,view=coordinator.view(),outcome=outcome,
            error=outcome == ReviewNumericCoordinator.Outcome.RELOAD_REQUIRED)
    }

    private fun ready(expected: State) = !expected.error && expected.view?.requiresReload == false
    fun apply(expected: State,action: ReviewNumericCoordinator.Action): Boolean {
        if (!ready(expected)) return false
        return enqueue(expected) {
            val outcome = coordinator.apply(requireNotNull(expected.view),action)
            State(workerId,view=coordinator.view(),outcome=outcome,
                error=outcome == ReviewNumericCoordinator.Outcome.RELOAD_REQUIRED)
        }
    }

    fun recommend(expected: State,seed: Long,allowed: Set<ReviewNumeric.Family>): Boolean {
        if (!ready(expected)) return false
        val copy = java.util.Set.copyOf(allowed)
        return enqueue(expected) {
            State(workerId,view=coordinator.view(),recommendation=coordinator.recommend(seed,copy))
        }
    }

    fun listSolved(expected: State): Boolean {
        if (!ready(expected)) return false
        return enqueue(expected) {
            State(workerId,view=coordinator.view(),solvedIds=coordinator.solvedIds())
        }
    }

    fun consult(expected: State,id: String): Boolean {
        if (!ready(expected)) return false
        return enqueue(expected) {
            State(workerId,view=coordinator.view(),consultation=coordinator.consult(id))
        }
    }

    companion object {
        @Volatile private var instance: ReviewNumericWorker? = null
        fun get(context: Context): ReviewNumericWorker = synchronized(this) {
            instance ?: ReviewNumericWorker(ReviewNumericStore(context.applicationContext))
                .also { instance = it }
        }
        fun isolated(store: ReviewNumericStore,beforeOperation: () -> Unit = {}): ReviewNumericWorker =
            ReviewNumericWorker(store,beforeOperation)
    }
    internal fun closeIsolated() = synchronized(gate) {
        check(this !== instance && !mutableState.value.busy)
        closed = true
        executor.shutdown()
    }
}
