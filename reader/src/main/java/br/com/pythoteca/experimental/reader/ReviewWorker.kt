package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import br.com.pythoteca.experimental.reader.assessment.AssessmentAcademicCommit
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidenceWriter
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingCoordinator
import br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore
import br.com.pythoteca.experimental.reader.assessment.AssessmentExchange
import br.com.pythoteca.experimental.reader.assessment.AssessmentRoute
import br.com.pythoteca.experimental.reader.assessment.AssessmentUsage
import br.com.pythoteca.experimental.reader.assessment.AssessmentWire
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process lifetime service. No Activity references, no UI-owned cancellation.
 * Only one operation in flight; callers observe the current state after reattachment.
 * Production navigation is not connected yet.
 */
internal class ReviewWorker private constructor(private val store: ReviewCheckpointStore,
    private val beforeOperation: () -> Unit = {},
    private val probePending: AssessmentPendingStore? = null,
    private val probeClock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val probeTimeoutMillis: Long = 30_000L) {
    init { require(probeTimeoutMillis in 1L..120_000L) }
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
        val assessmentProbeStatus: AssessmentProbeStatus? = null,
        val assessmentProbeRequest: UUID? = null,
        val assessmentPresentation: AssessmentPresentation.View = AssessmentPresentation.View()
    )
    enum class AssessmentProbeStatus { WAITING, COMPLETED, CANCELLED, TIMED_OUT, TECHNICAL_PENDING,
        RECOVERY_REQUIRED, UNSENT, INTERRUPTED, REJECTED, RELOAD_REQUIRED }
    enum class RecommendationStatus { STARTED, NO_ELIGIBLE, ROUND_EXHAUSTED, SHORT_ROUND, HISTORY_UNAVAILABLE, SLOT_OCCUPIED }
    private val executor = Executors.newSingleThreadExecutor()
    private val workerId = java.util.UUID.randomUUID().toString()
    private val mutableState = MutableStateFlow(State(workerId = workerId))
    private var closed = false
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var coordinator: ReviewCoordinator? = null // worker thread only
    private val gate = Any()
    private data class ProbeFlight(val owner: AssessmentPendingCoordinator,
        val record: AssessmentPendingStore.Record, val exchange: AssessmentExchange,
        val ticket: AssessmentRoute.Ticket, val revision: String,
        val items: List<ReviewBank.Activity>, val rubricRevision: Int)
    private var probeFlight: ProbeFlight? = null // worker thread only
    private var recoveryRequired = false
    private var recoveredProbe: AssessmentPendingStore.Record? = null
    private val unresolvedPhases = setOf(AssessmentPendingStore.Phase.PENDING,
        AssessmentPendingStore.Phase.IN_FLIGHT, AssessmentPendingStore.Phase.INTERRUPTED)

    /** An unresolved durable slot is not a live request. Until explicitly
     * recovered and abandoned, allow navigation but no academic mutations.
     * No store reads on the production (non-probe) worker.
     */
    private fun hasUnresolvedProbe(): Boolean {
        if (probeFlight != null || probePending == null) return false
        val record = probePending.load()
        recoveryRequired = record != null && record.phase in unresolvedPhases
        if (!recoveryRequired || recoveredProbe != record) recoveredProbe = null
        return recoveryRequired
    }
    private enum class ProbeEvent { RESPONSE, CANCEL, EXPIRE }

    // All mailbox/timer bookkeeping is under gate; only the worker accesses
    // ProbeFlight. Exactly one bounded queued terminal event, not an unbounded
    // executor queue. Accepted delivery is process-local, not durable.
    private data class Delivery(val request: UUID, val event: ProbeEvent,
                                val bytes: ByteArray = byteArrayOf())
    private var mailbox: Delivery? = null
    private var settlingRequest: UUID? = null
    private val timer = if (probePending != null) ScheduledThreadPoolExecutor(1).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    } else null
    private var timerTask: ScheduledFuture<*>? = null
    private var timerRequest: UUID? = null
    private var timerToken: Any? = null

    private fun enqueue(expected: State? = null, operation: () -> State): Boolean = synchronized(gate) {
        val before = mutableState.value
        if (closed || before.busy || before.generation == Long.MAX_VALUE) return@synchronized false
        if (expected != null && (expected.busy || expected != before)) return@synchronized false
        dispatchLocked(before, null, operation)
        true
    }

    /** Called only with gate held. Never publish an idle state between a
     * completed operation and the draining of an already accepted delivery.
     */
    private fun dispatchLocked(before: State, delivery: Delivery?, operation: () -> State) {
        settlingRequest = delivery?.request
        mutableState.value = before.copy(busy = true, outcome = null, error = false,
            assessmentPresentation = before.assessmentPresentation.copy(busy = true, canRevealReference = false))
        executor.execute {
            val next = try { beforeOperation(); operation() } catch (_: Exception) {
                coordinator = null
                probeFlight = null
                recoveredProbe = null
                recoveryRequired = probePending != null
                State(view = before.view, error = true)
            }
            synchronized(gate) {
                settlingRequest = null
                val active = probeFlight
                val selected = next.view
                val sameSession = active != null && selected != null &&
                    active.record.key.sessionId.toString() == selected.sessionId
                val sameQuestion = sameSession &&
                    active?.record?.key?.activityId == selected?.question?.id
                val recovered = recoveredProbe
                val recoveryForCurrent = recovered != null && selected != null &&
                    recovered.key.sessionId.toString() == selected.sessionId &&
                    recovered.key.activityId == selected.question.id
                val recoveryStatus = when {
                    recovered?.phase == AssessmentPendingStore.Phase.PENDING -> AssessmentProbeStatus.UNSENT
                    recovered?.phase == AssessmentPendingStore.Phase.INTERRUPTED -> AssessmentProbeStatus.INTERRUPTED
                    recoveryRequired -> AssessmentProbeStatus.RECOVERY_REQUIRED
                    else -> null
                }
                val presentation = AssessmentPresentation.project(selected, sameQuestion,
                    sameSession && !sameQuestion, recoveryStatus ?: next.assessmentProbeStatus,
                    next.error, recoveryForCurrent)
                val published = next.copy(busy = false, generation = before.generation + 1,
                    workerId = workerId, assessmentProbeRequest = active?.ticket?.identity?.requestId,
                    assessmentPresentation = presentation)
                val queued = mailbox
                mailbox = null
                if (queued != null && queued.request == published.assessmentProbeRequest &&
                    published.generation < Long.MAX_VALUE && !published.error) {
                    // Reserve the next owner operation before releasing the gate.
                    dispatchLocked(published, queued) { settleProbe(queued.request, queued.event, queued.bytes) }
                } else {
                    mutableState.value = published
                }
                syncTimerLocked()
            }
        }
    }

    /** Timer never touches the exchange or checkpoint. It submits a wakeup
     * tagged with the request identity; owner rechecks monotonic time.
     */
    private fun syncTimerLocked() {
        val scheduler = timer ?: return
        val active = probeFlight
        val waiting = active?.exchange?.waiting()
        val id = waiting?.ticket?.identity?.requestId
        if (id == null || closed || mutableState.value.generation == Long.MAX_VALUE) {
            timerTask?.cancel(false)
            timerTask = null
            timerRequest = null
            timerToken = null
            return
        }
        if (timerRequest == id && timerTask != null) return
        timerTask?.cancel(false)
        timerRequest = id
        val token = Any()
        timerToken = token
        val delay = (requireNotNull(waiting).deadlineMillis - probeClock()).coerceAtLeast(1L)
        timerTask = scheduler.schedule({
            synchronized(gate) {
                if (!closed && timerToken === token) {
                    timerTask = null
                    timerRequest = null
                    timerToken = null
                    offerDeliveryLocked(Delivery(id, ProbeEvent.EXPIRE), activeOnly = true)
                }
            }
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun offerDeliveryLocked(delivery: Delivery, activeOnly: Boolean): Boolean {
        val before = mutableState.value
        if (closed || before.generation == Long.MAX_VALUE) return false
        val matches = delivery.request == before.assessmentProbeRequest
        if (activeOnly && !matches) return false
        if (before.busy) {
            if (!matches || mailbox != null || settlingRequest == delivery.request ||
                before.generation >= Long.MAX_VALUE - 1) return false
            mailbox = delivery
            return true
        }
        dispatchLocked(before, delivery) { settleProbe(delivery.request, delivery.event, delivery.bytes) }
        return true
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
            if (probeFlight != null || hasUnresolvedProbe()) return@enqueue probeState(AssessmentProbeStatus.REJECTED)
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
            if (probeFlight != null || hasUnresolvedProbe()) return@enqueue probeState(AssessmentProbeStatus.REJECTED)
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
            if (probeFlight != null) return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            coordinator = ReviewCoordinator.resume(store, revision, copy)
            recoveredProbe = null
            hasUnresolvedProbe()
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
            val active = probeFlight
            if (active == null && hasUnresolvedProbe() && action !is ReviewCoordinator.Action.Move)
                return@enqueue State(view = current.view(), outcome = ReviewCoordinator.Outcome.REJECTED)
            var assessmentStatus: AssessmentProbeStatus? = null
            if (active != null && action == ReviewCoordinator.Action.Finish)
                return@enqueue State(view = current.view(), outcome = ReviewCoordinator.Outcome.REJECTED)
            // Cancel before a draft mutation of the assessed activity, including
            // a change and return to identical text (digest ABA). Other activities
            // remain editable. Do not continue after uncertain cancellation.
            if (active != null && action is ReviewCoordinator.Action.Draft &&
                current.view().question.id == active.record.key.activityId) {
                val cancelled = settleProbe(active.ticket.identity.requestId, ProbeEvent.CANCEL)
                if (cancelled.error || probeFlight != null) return@enqueue cancelled
                assessmentStatus = cancelled.assessmentProbeStatus
            }
            val outcome = current.apply(action)
            State(view = current.view(), outcome = outcome, assessmentProbeStatus = assessmentStatus)
        }
    }

    private fun probeState(status: AssessmentProbeStatus) =
        State(view = coordinator?.view(), assessmentProbeStatus = status)

    private fun probeUncertain(view: ReviewCoordinator.View?): State {
        probeFlight = null
        recoveredProbe = null
        recoveryRequired = probePending != null
        coordinator = null
        return State(view = view, error = true,
            assessmentProbeStatus = AssessmentProbeStatus.RELOAD_REQUIRED)
    }

    /** Shared preparation for isolated synchronous and split-phase probes.
     * No actual model or credential; the single route is synthetic and cannot fallback.
     */
    private fun beginProbe(expected: State, revision: String, copy: List<ReviewBank.Activity>,
                           rubricRevision: Int, pending: AssessmentPendingStore): State {
        if (probeFlight != null || hasUnresolvedProbe()) return probeState(AssessmentProbeStatus.REJECTED)
        val current = coordinator ?: return probeState(AssessmentProbeStatus.REJECTED)
        val view = current.view()
        if (view != expected.view || view.requiresReload || view.finished ||
            view.question.format != "text" || view.response.draft.isBlank() ||
            view.response.assessmentEvidence != null) return probeState(AssessmentProbeStatus.REJECTED)
        // Verify the complete durable session against original content before
        // starting any pending transition; never infer from a UI snapshot.
        val saved = store.load() ?: return probeUncertain(expected.view)
        val verified = ReviewCoordinator.resume(store, revision, copy)
            ?: return probeUncertain(expected.view)
        if (verified.view() != view || saved.sessionId != view.sessionId)
            return probeUncertain(expected.view)
        val existing = pending.load()
        val owner = AssessmentPendingCoordinator(store, pending)
        val attemptId = UUID.randomUUID()
        val prepared = if (existing != null && existing.key.sessionId.toString() != saved.sessionId) {
            // Prove the original terminal record against its full local archive
            // before replacing it; never recover it using new session content.
            owner.replaceArchivedTerminal(existing, revision, copy, view.question.id,
                rubricRevision, attemptId, true)
        } else {
            if (existing != null && (existing.key.publicationRevision != revision ||
                    existing.key.rubricRevision != rubricRevision))
                return probeState(AssessmentProbeStatus.REJECTED)
            val recovered = owner.recover(revision, copy, rubricRevision)
            if (recovered.status == AssessmentPendingCoordinator.Status.RELOAD_REQUIRED ||
                recovered.status == AssessmentPendingCoordinator.Status.CONFLICT)
                return probeUncertain(expected.view)
            when (recovered.status) {
                AssessmentPendingCoordinator.Status.EMPTY ->
                    owner.create(revision, copy, view.question.id, rubricRevision, attemptId)
                AssessmentPendingCoordinator.Status.CANCELLED,
                AssessmentPendingCoordinator.Status.INVALIDATED,
                AssessmentPendingCoordinator.Status.COMPLETED ->
                    owner.replaceTerminal(requireNotNull(recovered.record), revision, copy,
                        view.question.id, rubricRevision, attemptId, true)
                else -> return probeState(AssessmentProbeStatus.REJECTED)
            }
        }
        if (prepared.status == AssessmentPendingCoordinator.Status.RELOAD_REQUIRED ||
            prepared.status == AssessmentPendingCoordinator.Status.CONFLICT)
            return probeUncertain(expected.view)
        if (prepared.status != AssessmentPendingCoordinator.Status.CURRENT)
            return probeState(AssessmentProbeStatus.REJECTED)
        val record = requireNotNull(prepared.record)
        val scope = AssessmentContract.Scope(
            copy.single { it.id() == view.question.id }.primaryDiscipline(), AssessmentContract.Mode.CONTEXTUAL)
        val model = AssessmentContract.Model("synthetic", "synthetic", "fixture", scope,
            true, true, true, AssessmentContract.Price.VERIFIED_FREE,
            AssessmentContract.Availability.AVAILABLE)
        val candidate = AssessmentRoute.Candidate(model,
            AssessmentUsage.QuotaScope("synthetic", UUID.randomUUID(), "fixture"))
        val exchange = AssessmentExchange(AssessmentRoute(record.key.attemptId,
            record.key.activityDigest, rubricRevision, record.key.purpose, scope, 1, false), probeTimeoutMillis)
        val ticket = requireNotNull(exchange.issue(listOf(candidate), UUID.randomUUID(), probeClock())).ticket
        val issued = owner.issue(record, ticket.identity, revision, copy, rubricRevision, true)
        if (issued.status != AssessmentPendingCoordinator.Status.CURRENT)
            return probeUncertain(expected.view)
        val flight = requireNotNull(issued.record)
        probeFlight = ProbeFlight(owner, flight, exchange, ticket, revision, copy, rubricRevision)
        return probeState(AssessmentProbeStatus.WAITING)
    }

    /** One owner settles a bounded simulated callback. No raw output is retained
     * or projected. The bounded mailbox hands terminal events to the owner.
     */
    private fun settleProbe(request: UUID, event: ProbeEvent, bytes: ByteArray = byteArrayOf()): State {
        val active = probeFlight ?: return probeState(AssessmentProbeStatus.REJECTED)
        if (active.ticket.identity.requestId != request) return probeState(AssessmentProbeStatus.REJECTED)
        val pending = requireNotNull(probePending)
        val view = coordinator?.view() ?: return probeUncertain(null)
        if (view.requiresReload) return probeUncertain(view)
        val checked = active.owner.inspectCallback(active.ticket.identity,
            active.revision, active.items, active.rubricRevision)
        if (checked.status == AssessmentPendingCoordinator.Status.INVALIDATED) {
            active.exchange.cancel(probeClock())
            probeFlight = null
            return probeState(AssessmentProbeStatus.CANCELLED)
        }
        if (checked.status != AssessmentPendingCoordinator.Status.CURRENT ||
            checked.record != active.record) return probeUncertain(view)
        val now = probeClock()
        when (event) {
            ProbeEvent.EXPIRE -> if (!active.exchange.expire(now))
                return probeState(AssessmentProbeStatus.WAITING)
            ProbeEvent.CANCEL -> active.exchange.cancel(now)
            ProbeEvent.RESPONSE -> {
                val received = active.exchange.response(active.ticket, now, bytes)
                if (received != AssessmentExchange.Event.ACCEPTED &&
                    received != AssessmentExchange.Event.TIMED_OUT) return probeUncertain(view)
            }
        }
        val result = active.exchange.view().result ?: return probeUncertain(view)
        if (result is AssessmentContract.Result.Technical) {
            if (pending.cancel(active.record) == null) return probeUncertain(view)
            probeFlight = null
            return probeState(when (result.failure) {
                AssessmentContract.Failure.CANCELLED -> AssessmentProbeStatus.CANCELLED
                AssessmentContract.Failure.TIMEOUT -> AssessmentProbeStatus.TIMED_OUT
                else -> AssessmentProbeStatus.TECHNICAL_PENDING
            })
        }
        val saved = store.load() ?: return probeUncertain(view)
        val candidate = AssessmentAcademicCommit.prepare(active.record, active.ticket.identity,
            result, saved, active.revision, active.items, active.rubricRevision)
            ?: return probeUncertain(view)
        val written = AssessmentEvidenceWriter(store, pending).commit(candidate, active.revision,
            active.items, active.rubricRevision)
        if (written != AssessmentEvidenceWriter.Outcome.SAVED) return probeUncertain(view)
        if (active.owner.inspect(active.revision, active.items, active.rubricRevision).status !=
            AssessmentPendingCoordinator.Status.COMPLETED) return probeUncertain(view)
        coordinator = ReviewCoordinator.resume(store, active.revision, active.items)
            ?: return probeUncertain(view)
        probeFlight = null
        return probeState(AssessmentProbeStatus.COMPLETED)
    }

    /** Prior synchronous regression probe; uses the same split-phase helpers. */
    internal fun runAssessmentProbe(expected: State, revision: String,
                                    items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean {
        val pending = probePending ?: return false
        require(items.size in 1..50 && rubricRevision > 0)
        val copy = snapshot(items)
        return enqueue(expected) {
            val started = beginProbe(expected, revision, copy, rubricRevision, pending)
            if (started.assessmentProbeStatus != AssessmentProbeStatus.WAITING) started
            else settleProbe(requireNotNull(probeFlight).ticket.identity.requestId, ProbeEvent.RESPONSE,
                """{"result":"correta"}""".toByteArray(Charsets.UTF_8))
        }
    }

    /** Only isolated fixtures can exercise this interface. No network. */
    internal fun beginAssessmentProbe(expected: State, revision: String,
                                      items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean {
        val pending = probePending ?: return false
        require(items.size in 1..50 && rubricRevision > 0)
        val copy = snapshot(items)
        return enqueue(expected) { beginProbe(expected, revision, copy, rubricRevision, pending) }
    }

    internal fun receiveAssessmentProbe(request: UUID, bytes: ByteArray): Boolean {
        if (probePending == null) return false
        // Bound our copy; an oversized body is represented as invalid, not truncated.
        val copy = if (bytes.size <= AssessmentWire.MAX_RESPONSE_BYTES) bytes.copyOf() else byteArrayOf()
        return synchronized(gate) { offerDeliveryLocked(Delivery(request, ProbeEvent.RESPONSE, copy), false) }
    }

    internal fun cancelAssessmentProbe(expected: State, request: UUID): Boolean =
        probePending != null && enqueue(expected) { settleProbe(request, ProbeEvent.CANCEL) }

    internal fun expireAssessmentProbe(request: UUID): Boolean =
        probePending != null && synchronized(gate) {
            offerDeliveryLocked(Delivery(request, ProbeEvent.EXPIRE), false)
        }

    /** Explicit same-session recovery. The caller supplies verified original
     * content and rubric; a mismatch must not invalidate or erase the slot.
     * No exchange, provider selection, timer or resend is created.
     */
    internal fun recoverAssessmentProbe(expected: State, revision: String,
                                        items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean {
        val pending = probePending ?: return false
        require(items.size in 1..50 && rubricRevision > 0)
        val copy = snapshot(items)
        return enqueue(expected) {
            if (probeFlight != null) return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            val view = coordinator?.view() ?: return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            if (view != expected.view || view.requiresReload) return@enqueue probeUncertain(view)
            val saved = store.load() ?: return@enqueue probeUncertain(view)
            val original = pending.load()
            if (original == null) {
                recoveredProbe = null
                recoveryRequired = false
                return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            }
            if (original.key.sessionId.toString() != saved.sessionId ||
                original.key.publicationRevision != revision ||
                original.key.rubricRevision != rubricRevision ||
                saved.publicationRevision != revision || saved.activityIds != copy.map { it.id() })
                return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            val verified = ReviewCoordinator.resume(store, revision, copy)
                ?: return@enqueue probeUncertain(view)
            if (verified.view() != view) return@enqueue probeUncertain(view)
            val index = saved.activityIds.indexOf(original.key.activityId)
            val purpose = when (saved.checkpoint.purpose) {
                ReviewSession.Purpose.RECOVERY -> AssessmentUsage.Purpose.RECOVERY
                ReviewSession.Purpose.DIAGNOSTIC -> AssessmentUsage.Purpose.DIAGNOSTIC
            }
            if (index < 0 || saved.checkpoint.activityDigests.getOrNull(index) != original.key.activityDigest ||
                purpose != original.key.purpose) return@enqueue probeUncertain(view)
            val owner = AssessmentPendingCoordinator(store, pending)
            val result = owner.recover(revision, copy, rubricRevision)
            recoveredProbe = null
            recoveryRequired = false
            when (result.status) {
                AssessmentPendingCoordinator.Status.INTERRUPTED,
                AssessmentPendingCoordinator.Status.CURRENT -> {
                    val record = requireNotNull(result.record)
                    if (record.phase !in setOf(AssessmentPendingStore.Phase.PENDING,
                            AssessmentPendingStore.Phase.INTERRUPTED)) return@enqueue probeUncertain(view)
                    recoveredProbe = record
                    recoveryRequired = true
                    probeState(if (record.phase == AssessmentPendingStore.Phase.PENDING)
                        AssessmentProbeStatus.UNSENT else AssessmentProbeStatus.INTERRUPTED)
                }
                AssessmentPendingCoordinator.Status.COMPLETED -> {
                    coordinator = ReviewCoordinator.resume(store, revision, copy)
                        ?: return@enqueue probeUncertain(view)
                    probeState(AssessmentProbeStatus.COMPLETED)
                }
                AssessmentPendingCoordinator.Status.CANCELLED,
                AssessmentPendingCoordinator.Status.INVALIDATED -> probeState(AssessmentProbeStatus.CANCELLED)
                else -> probeUncertain(view)
            }
        }
    }

    /** Abandon only the explicitly recovered, still-identical pending record.
     * Does not prove remote non-delivery or authorize a subsequent request.
     */
    internal fun abandonRecoveredProbe(expected: State, revision: String,
                                        items: List<ReviewBank.Activity>, rubricRevision: Int): Boolean {
        val pending = probePending ?: return false
        require(items.size in 1..50 && rubricRevision > 0)
        val copy = snapshot(items)
        return enqueue(expected) {
            val record = recoveredProbe ?: return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            val view = coordinator?.view() ?: return@enqueue probeUncertain(null)
            if (probeFlight != null || view != expected.view || view.requiresReload ||
                revision != record.key.publicationRevision || rubricRevision != record.key.rubricRevision)
                return@enqueue probeState(AssessmentProbeStatus.REJECTED)
            if (pending.load() != record) return@enqueue probeUncertain(view)
            val saved = store.load() ?: return@enqueue probeUncertain(view)
            if (saved.sessionId != record.key.sessionId.toString() ||
                saved.publicationRevision != revision || saved.activityIds != copy.map { it.id() })
                return@enqueue probeUncertain(view)
            val verified = ReviewCoordinator.resume(store, revision, copy)
                ?: return@enqueue probeUncertain(view)
            if (verified.view() != view) return@enqueue probeUncertain(view)
            val owner = AssessmentPendingCoordinator(store, pending)
            val checked = owner.recover(revision, copy, rubricRevision)
            if (checked.record != record || checked.status !in setOf(
                    AssessmentPendingCoordinator.Status.CURRENT,
                    AssessmentPendingCoordinator.Status.INTERRUPTED))
                return@enqueue probeUncertain(view)
            if (pending.cancel(record) == null) return@enqueue probeUncertain(view)
            recoveredProbe = null
            recoveryRequired = false
            probeState(AssessmentProbeStatus.CANCELLED)
        }
    }

    /** Explicitly archive a completed session, then expose the empty active slot. */
    fun archive(expected: State): Boolean = enqueue(expected) {
        if (probeFlight != null || hasUnresolvedProbe()) return@enqueue State(view = coordinator?.view(),
            outcome = ReviewCoordinator.Outcome.REJECTED)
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
                                             clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
                                             timeoutMillis: Long = 30_000L,
                                             beforeOperation: () -> Unit = {}): ReviewWorker =
            ReviewWorker(store, beforeOperation, pending, clock, timeoutMillis)
    }
    /** Test-only lifecycle; production singleton is never shut down by an Activity. */
    internal fun closeIsolated() {
        synchronized(gate) {
            check(this !== instance && !mutableState.value.busy)
            closed = true
            mailbox = null
            timerTask?.cancel(false)
            timerTask = null
            timerRequest = null
            timerToken = null
            timer?.shutdownNow()
            executor.shutdown()
        }
    }
}
