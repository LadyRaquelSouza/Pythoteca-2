package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import br.com.pythoteca.experimental.reader.assessment.AssessmentAcademicCommit
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidenceWriter
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingCoordinator
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process lifetime service. No Activity references, no UI-owned cancellation.
 * Only one operation in flight; callers observe the current state after reattachment.
 * Production navigation is not connected yet.
 */
internal class ReviewWorker private constructor(private val store: ReviewCheckpointStore,
    private val beforeOperation: () -> Unit = {},
    private val probePending: AssessmentPendingStore? = null) {
    data class State(
        val busy: Boolean = false,
        val view: ReviewCoordinator.View? = null,
        val outcome: ReviewCoordinator.Outcome? = null,
        val error: Boolean = false,
        val generation: Long = 0,
        val workerId: String = "",
        val recommendationStatus: RecommendationStatus? = null,
        val recommendations: List<ReviewSession.Recommendation> = emptyList(),
        val selection: ReviewSession.ContinuingSelection? = null,
        val capacity: ReviewCheckpointStore.Capacity? = null,
        val capacityUnavailable: Boolean = false,
        val assessmentProbeStatus: AssessmentProbeStatus? = null
    )
    enum class AssessmentProbeStatus { COMPLETED, REJECTED, RELOAD_REQUIRED }
    enum class RecommendationStatus { STARTED, NO_ELIGIBLE, ROUND_EXHAUSTED, SHORT_ROUND, HISTORY_UNAVAILABLE, SLOT_OCCUPIED }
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

    /** Explicit opt-in; never silently replace unavailable history with empty evidence.
     * Caller supplies authenticated bank and verified current module eligibility.
     * Editorial v1 supports only quiz and text; no executable capability advertised.
     */
    fun startRecommended(expected: State, revision: String, bank: List<ReviewBank.Activity>,
                         availableModules: Set<String>, knownModules: Set<String>,
                         request: ReviewSession.Request,
                         round: ReviewSession.Round = ReviewSession.Round.FRESH,
                         acceptShort: Boolean = false,
                         seed: Long = java.util.concurrent.ThreadLocalRandom.current().nextLong()): Boolean {
        require(revision.matches(Regex("[0-9a-f]{40}")))
        require(bank.size <= 20000)
        require(request.purpose == ReviewSession.Purpose.RECOVERY)
        val copy = snapshot(bank)
        val available = availableModules.toSet()
        val known = knownModules.toSet()
        val options = request.copy(formats = request.formats.toSet())
        return enqueue(expected) {
            if (store.load() != null) {
                State(view = coordinator?.view(), recommendationStatus = RecommendationStatus.SLOT_OCCUPIED)
            } else {
                val history = try { store.recommendationHistory() } catch (_: Exception) { null }
                if (history == null) {
                    State(view = coordinator?.view(), recommendationStatus = RecommendationStatus.HISTORY_UNAVAILABLE)
                } else {
                    val candidates = copy.map { a ->
                        ReviewSession.Activity(a.id(), java.util.Set.copyOf(a.modules()),
                            java.util.Set.copyOf(a.disciplines()), a.primaryDiscipline(), a.family(),
                            a.difficulty(), when (a.format()) {
                                "quiz" -> ReviewSession.Format.SINGLE_CHOICE
                                "text" -> ReviewSession.Format.TEXT
                                else -> error("Unsupported review format")
                            })
                    }
                    val selection = ReviewSession.continuing(candidates, available, known, options,
                        revision, ReviewEvidence.consolidate(history, revision,
                            copy.associate { it.id() to ReviewController.activityDigest(it) }),seed,round)
                    val ranked = selection.recommendations
                    if (selection.eligibleCount == 0) {
                        State(recommendationStatus = RecommendationStatus.NO_ELIGIBLE,selection=selection)
                    } else if (ranked.isEmpty()) {
                        State(recommendationStatus = RecommendationStatus.ROUND_EXHAUSTED,selection=selection)
                    } else if (selection.exhausted && !acceptShort) {
                        State(recommendationStatus = RecommendationStatus.SHORT_ROUND,selection=selection)
                    } else {
                        val byId = copy.associateBy { it.id() }
                        val selected = ranked.map { byId.getValue(it.activity.id) }
                        val next = ReviewCoordinator.start(store, revision, selected, options.purpose)
                        coordinator = next
                        State(view = next.view(), recommendationStatus = RecommendationStatus.STARTED,
                            recommendations = java.util.List.copyOf(ranked),selection=selection)
                    }
                }
            }
        }
    }

    /** Metadata query on the same serialized worker; preserves active coordinator. */
    fun inspectCapacity(expected: State): Boolean = enqueue(expected) {
        val capacity = try { store.capacity() } catch (_: Exception) { null }
        expected.copy(busy=false,capacity=capacity,capacityUnavailable=capacity == null)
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

    /** Isolated synthetic experiment only: exercise the existing worker owner,
     * persist and reconcile one fixed result, then refresh the review coordinator.
     * Not an asynchronous exchange, provider adapter, authorization or UI action.
     * No production instance has a probePending store.
     */
    internal fun runAssessmentProbe(expected: State, revision: String,
                                    items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean {
        val pending = probePending ?: return false
        require(items.size in 1..50 && rubricRevision > 0)
        val copy = snapshot(items)
        return enqueue(expected) {
            fun rejected() = State(view = coordinator?.view(),
                assessmentProbeStatus = AssessmentProbeStatus.REJECTED)
            fun uncertain(): State {
                coordinator = null
                return State(view = expected.view, error = true,
                    assessmentProbeStatus = AssessmentProbeStatus.RELOAD_REQUIRED)
            }
            val current = coordinator ?: return@enqueue rejected()
            val view = current.view()
            if (view != expected.view || view.requiresReload || view.finished ||
                view.question.format != "text" || view.response.draft.isBlank() ||
                view.response.assessmentEvidence != null) return@enqueue rejected()
            // Verify the complete durable session against original content before
            // starting any pending transition; never infer from a UI snapshot.
            val saved = store.load() ?: return@enqueue uncertain()
            val verified = ReviewCoordinator.resume(store, revision, copy)
                ?: return@enqueue uncertain()
            if (verified.view() != view || saved.sessionId != view.sessionId)
                return@enqueue uncertain()
            val existing = pending.load()
            // No cross-session release and no rubric-change inference in this probe.
            if (existing != null && (existing.key.sessionId.toString() != saved.sessionId ||
                    existing.key.publicationRevision != revision ||
                    existing.key.rubricRevision != rubricRevision)) return@enqueue rejected()
            val owner = AssessmentPendingCoordinator(store, pending)
            val recovered = owner.recover(revision, copy, rubricRevision)
            if (recovered.status == AssessmentPendingCoordinator.Status.RELOAD_REQUIRED ||
                recovered.status == AssessmentPendingCoordinator.Status.CONFLICT)
                return@enqueue uncertain()
            val attemptId = UUID.randomUUID()
            val prepared = when (recovered.status) {
                AssessmentPendingCoordinator.Status.EMPTY ->
                    owner.create(revision, copy, view.question.id, rubricRevision, attemptId)
                AssessmentPendingCoordinator.Status.CANCELLED,
                AssessmentPendingCoordinator.Status.INVALIDATED,
                AssessmentPendingCoordinator.Status.COMPLETED ->
                    owner.replaceTerminal(requireNotNull(recovered.record), revision, copy,
                        view.question.id, rubricRevision, attemptId, true)
                else -> return@enqueue rejected() // no automatic resend
            }
            if (prepared.status == AssessmentPendingCoordinator.Status.RELOAD_REQUIRED ||
                prepared.status == AssessmentPendingCoordinator.Status.CONFLICT)
                return@enqueue uncertain()
            if (prepared.status != AssessmentPendingCoordinator.Status.CURRENT)
                return@enqueue rejected()
            val record = requireNotNull(prepared.record)
            val identity = record.key.identity(UUID.randomUUID(), 1)
            val issued = owner.issue(record, identity, revision, copy, rubricRevision, true)
            if (issued.status != AssessmentPendingCoordinator.Status.CURRENT)
                return@enqueue uncertain()
            val flight = requireNotNull(issued.record)
            // Fixed synthetic CORRECT intentionally tests that evidence cannot
            // promote academic progress or unlock reference material.
            val accepted = owner.inspectCallback(identity, revision, copy, rubricRevision)
            if (accepted.status != AssessmentPendingCoordinator.Status.CURRENT ||
                accepted.record != flight) return@enqueue uncertain()
            val candidate = AssessmentAcademicCommit.prepare(flight, identity,
                AssessmentContract.Result.Academic(AssessmentContract.Verdict.CORRECT),
                saved, revision, copy, rubricRevision) ?: return@enqueue uncertain()
            val written = AssessmentEvidenceWriter(store, pending).commit(candidate, revision, copy,
                rubricRevision)
            if (written != AssessmentEvidenceWriter.Outcome.SAVED)
                return@enqueue uncertain()
            val completed = owner.inspect(revision, copy, rubricRevision)
            if (completed.status != AssessmentPendingCoordinator.Status.COMPLETED)
                return@enqueue uncertain()
            // The old coordinator retains pre-evidence checkpoint bytes. Rebuild
            // it before any subsequent action or projection on this worker.
            val refreshed = ReviewCoordinator.resume(store, revision, copy)
                ?: return@enqueue uncertain()
            coordinator = refreshed
            State(view = refreshed.view(), assessmentProbeStatus = AssessmentProbeStatus.COMPLETED)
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

        /** Only disposable instrumentation fixtures may install the probe store. */
        internal fun isolatedAssessmentProbe(store: ReviewCheckpointStore,
                                             pending: AssessmentPendingStore,
                                             beforeOperation: () -> Unit = {}): ReviewWorker =
            ReviewWorker(store, beforeOperation, pending)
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
