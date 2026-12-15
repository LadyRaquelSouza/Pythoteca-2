package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object ReviewWorkerCheck {
    fun run(context: Context) {
        val name = "review-worker-" + UUID.randomUUID()
        val store = ReviewCheckpointStore(context,name)
        val revision = "a".repeat(40)
        val item = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val worker = ReviewWorker.isolated(store) {
            entered.countDown()
            check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
        }
        fun idle(w: ReviewWorker): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy) }
        }
        try {
            check(ReviewWorker.get(context) === ReviewWorker.get(context.applicationContext))
            check(worker.start(revision,listOf(item),ReviewSession.Purpose.RECOVERY))
            check(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
            check(worker.state.value.busy)
            check(worker.state.value.assessmentPresentation.busy) { "H2D: projection check 35" }
            check(!worker.state.value.assessmentPresentation.canRevealReference) { "H2D: projection check 36" }
            check(!worker.resume(revision,listOf(item)))
            check(!worker.start(revision,listOf(item),ReviewSession.Purpose.RECOVERY))
            release.countDown()
            val initial = idle(worker)
            check(initial.view != null)
            check(initial.assessmentPresentation.question == AssessmentPresentation.Question.OBJECTIVE) { "H2D: projection check 42" }
            check(!initial.assessmentPresentation.canRevealReference) { "H2D: projection check 43" }
            check(worker.apply(initial,ReviewCoordinator.Action.Draft("b")))
            val drafted = idle(worker)
            check(drafted.outcome == ReviewCoordinator.Outcome.SAVED)
            val view = requireNotNull(drafted.view)
            check(view.response.draft == "b")
            check(!worker.apply(initial,ReviewCoordinator.Action.Submit))
            check(worker.state.value.view == view)
            check(worker.apply(drafted,ReviewCoordinator.Action.Draft("")))
            val returned = idle(worker)
            check(returned.view == initial.view && returned.generation > initial.generation)
            check(!worker.apply(initial,ReviewCoordinator.Action.Draft("a")))
            check(worker.apply(returned,ReviewCoordinator.Action.Draft("b")))
            val redrafted = idle(worker)
            check(redrafted.view == view && redrafted.generation > drafted.generation)
            check(!worker.apply(drafted,ReviewCoordinator.Action.Submit))
            check(worker.apply(redrafted,ReviewCoordinator.Action.Submit))
            val submitted = idle(worker)
            check(submitted.outcome == ReviewCoordinator.Outcome.SAVED)
            check(submitted.view?.response?.result == ReviewController.Result.CORRECT)
            check(submitted.assessmentPresentation.canRevealReference) { "H2D: projection check 63" }
            val fresh = ReviewWorker.isolated(ReviewCheckpointStore(context,name))
            try {
                check(fresh.resume(revision,listOf(item)))
                check(idle(fresh).view == submitted.view)
                check(!fresh.apply(submitted,ReviewCoordinator.Action.Finish))
                check(fresh.apply(fresh.state.value,ReviewCoordinator.Action.Finish))
                check(idle(fresh).view?.finished == true)
                check(worker.apply(submitted,ReviewCoordinator.Action.Hint))
                check(idle(worker).outcome == ReviewCoordinator.Outcome.RELOAD_REQUIRED)
                check(worker.state.value.assessmentPresentation.question == AssessmentPresentation.Question.UNAVAILABLE) { "H2D: projection check 73" }
                check(!worker.state.value.assessmentPresentation.canRevealReference) { "H2D: projection check 74" }
                check(worker.resume(revision,listOf(item)))
                check(idle(worker).view?.finished == true)
                check(worker.resume("b".repeat(40),listOf(item)))
                check(idle(worker).error)
                check(worker.resume(revision,listOf(item)))
                check(idle(worker).view?.finished == true)
            } finally { idle(fresh); fresh.closeIsolated() }
            checkAssessmentProbe(context)
            checkSplitAssessmentProbe(context)
            checkBoundedAssessmentDelivery(context)
            checkAssessmentRecovery(context)
            checkArchivedAssessmentTransition(context)
            checkOfflineTransportBoundary()
            AssessmentOfflineTransportCheck.run()
            SyntheticAssessmentAdapterCheck.run()
            SyntheticProviderEnvelopeCheck.run()
            android.util.Log.i("PythotecaProbe", "ASSESSMENT_OFFLINE_LIFECYCLE_OK")
            android.util.Log.i("PythotecaProbe","REVIEW_WORKER_OK")
        } finally {
            release.countDown()
            idle(worker)
            worker.closeIsolated()
            check(!worker.resume(revision,listOf(item)))
            AtomicFile(File(context.noBackupFilesDir,name)).delete()
        }
    }

    private fun checkAssessmentProbe(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),
            "review-worker-assessment-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        val store = ReviewCheckpointStore(isolated)
        val pending = br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore(isolated)
        val revision = "d".repeat(40)
        val items = (1..2).map { n ->
            ReviewBank.Activity("rev-000" + n, "Synthetic " + n, listOf("aula101"),
                listOf("java"), "java", listOf("objective"), "family", 1,
                "text", "Prompt", listOf("Hint"), "Reference", "Explanation", 2,
                emptyList(), null)
        }
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val pause = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = ReviewWorker.isolatedAssessmentProbe(store, pending) {
            if (pause.compareAndSet(true, false)) {
                entered.countDown()
                check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
            }
        }
        fun idle(w: ReviewWorker): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy) }
        }
        try {
            check(!ReviewWorker.get(context).runAssessmentProbe(
                ReviewWorker.get(context).state.value, revision, items, 1))
            check(worker.start(revision, items, ReviewSession.Purpose.RECOVERY))
            val initial = idle(worker)
            check(worker.runAssessmentProbe(initial, revision, items, 1))
            val blank = idle(worker)
            check(blank.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(pending.load() == null)
            check(worker.apply(blank, ReviewCoordinator.Action.Draft("Synthetic first")))
            val drafted = idle(worker)
            val before = requireNotNull(store.load())
            pause.set(true)
            check(worker.runAssessmentProbe(drafted, revision, items, 1))
            check(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
            check(!worker.apply(drafted, ReviewCoordinator.Action.Draft("Late edit")))
            check(!worker.archive(drafted))
            check(!worker.runAssessmentProbe(drafted, revision, items, 1))
            release.countDown()
            val first = idle(worker)
            check(first.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            check(!first.error && first.view?.response?.result == ReviewController.Result.UNANSWERED)
            check(first.view?.response?.assessmentEvidence != null)
            check(first.view?.solution == null && first.view?.hints?.isEmpty() == true)
            val firstSaved = requireNotNull(store.load())
            val terminal = requireNotNull(pending.load())
            check(terminal.phase == br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore.Phase.COMPLETED)
            check(firstSaved.checkpoint.responses[0].draft == before.checkpoint.responses[0].draft)
            check(firstSaved.checkpoint.responses[1] == before.checkpoint.responses[1])
            check(!worker.apply(drafted, ReviewCoordinator.Action.Move(1)))
            check(worker.apply(first, ReviewCoordinator.Action.Draft("Overwrite")))
            val frozen = idle(worker)
            check(frozen.outcome == ReviewCoordinator.Outcome.REJECTED)
            check(store.load() == firstSaved)
            check(worker.apply(frozen, ReviewCoordinator.Action.Solution))
            val protected = idle(worker)
            check(protected.outcome == ReviewCoordinator.Outcome.REJECTED)
            check(worker.apply(protected, ReviewCoordinator.Action.Move(1)))
            val moved = idle(worker)
            check(moved.outcome == ReviewCoordinator.Outcome.SAVED && moved.view?.position == 1)
            check(worker.apply(moved, ReviewCoordinator.Action.Draft("Synthetic second")))
            val secondDraft = idle(worker)
            check(worker.runAssessmentProbe(secondDraft, revision, items, 1))
            val second = idle(worker)
            check(second.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            val secondSaved = requireNotNull(store.load())
            check(secondSaved.checkpoint.responses[0] == firstSaved.checkpoint.responses[0])
            check(secondSaved.checkpoint.responses[1].assessmentEvidence != null)
            val nextTerminal = requireNotNull(pending.load())
            check(nextTerminal.key.attemptId != terminal.key.attemptId && nextTerminal.version > terminal.version)
            check(second.view?.response?.result == ReviewController.Result.UNANSWERED && second.view?.solution == null)
            check(worker.runAssessmentProbe(second, revision, items, 1))
            check(idle(worker).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(store.load() == secondSaved && pending.load() == nextTerminal)
            android.util.Log.i("PythotecaProbe", "REVIEW_ASSESSMENT_WORKER_OK")
        } finally {
            release.countDown()
            idle(worker)
            worker.closeIsolated()
            check(dir.deleteRecursively())
        }
    }

    private fun checkSplitAssessmentProbe(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),
            "review-worker-exchange-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        val store = ReviewCheckpointStore(isolated)
        val pending = br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore(isolated)
        val revision = "e".repeat(40)
        val items = (1..2).map { n ->
            ReviewBank.Activity("rev-000" + n, "Synthetic " + n, listOf("aula101"),
                listOf("java"), "java", listOf("objective"), "family", 1,
                "text", "Prompt", listOf("Hint"), "Reference", "Explanation", 2,
                emptyList(), null)
        }
        val clock = java.util.concurrent.atomic.AtomicLong(1000L)
        val worker = ReviewWorker.isolatedAssessmentProbe(store, pending, clock = { clock.get() })
        fun idle(): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (worker.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            return worker.state.value.also { check(!it.busy && !it.error) }
        }
        fun apply(action: ReviewCoordinator.Action): ReviewWorker.State {
            check(worker.apply(worker.state.value, action))
            return idle()
        }
        fun begin(): UUID {
            check(worker.beginAssessmentProbe(worker.state.value, revision, items, 1))
            val state = idle()
            check(state.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.WAITING)
            check(state.assessmentPresentation.question == AssessmentPresentation.Question.WAITING) { "H2D: projection check 221" }
            check(!state.assessmentPresentation.canRevealReference) { "H2D: projection check 222" }
            return requireNotNull(state.assessmentProbeRequest)
        }
        fun receive(id: UUID, bytes: ByteArray): ReviewWorker.State {
            check(worker.receiveAssessmentProbe(id, bytes))
            return idle()
        }
        val response = """{"result":"correta","feedback":"Reference"}""".toByteArray(Charsets.UTF_8)
        try {
            check(worker.start(revision, items, ReviewSession.Purpose.RECOVERY))
            idle()
            apply(ReviewCoordinator.Action.Draft("First"))
            check(worker.state.value.assessmentPresentation.question == AssessmentPresentation.Question.UNCONFIRMED) { "H2D: projection check 234" }
            val first = begin()
            val original = requireNotNull(store.load())
            // A different request cannot settle the live one.
            check(receive(UUID.randomUUID(), response).assessmentProbeStatus ==
                ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(worker.state.value.assessmentProbeRequest == first && store.load() == original)
            check(worker.state.value.assessmentPresentation.question == AssessmentPresentation.Question.WAITING) { "H2D: projection check 241" }
            check(worker.state.value.assessmentPresentation.notice == AssessmentPresentation.Notice.NONE) { "H2D: projection check 242" }
            check(worker.expireAssessmentProbe(first))
            check(idle().assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.WAITING)
            // Editing the assessed answer cancels before mutation, including ABA.
            check(apply(ReviewCoordinator.Action.Draft("Changed")).outcome == ReviewCoordinator.Outcome.SAVED)
            check(worker.state.value.assessmentPresentation.question == AssessmentPresentation.Question.UNCONFIRMED) { "H2D: projection check 247" }
            check(worker.state.value.assessmentPresentation.notice == AssessmentPresentation.Notice.CANCELLED) { "H2D: projection check 248" }
            check(worker.state.value.assessmentProbeRequest == null)
            apply(ReviewCoordinator.Action.Draft("First"))
            check(receive(first, response).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(store.load()!!.checkpoint.responses[0].assessmentEvidence == null)

            val timeout = begin()
            clock.addAndGet(30_000L)
            // At the exclusive deadline even valid bytes cannot become evidence.
            check(receive(timeout, response).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.TIMED_OUT)
            check(worker.state.value.assessmentPresentation.notice == AssessmentPresentation.Notice.TIMEOUT) { "H2D: projection check 258" }
            check(worker.state.value.assessmentPresentation.question == AssessmentPresentation.Question.UNCONFIRMED) { "H2D: projection check 259" }
            check(worker.state.value.assessmentProbeRequest == null)
            check(store.load()!!.checkpoint.responses[0].assessmentEvidence == null)

            val malformed = begin()
            check(receive(malformed, """{"result":"correta","extra":"bad"}""".toByteArray()).assessmentProbeStatus ==
                ReviewWorker.AssessmentProbeStatus.TECHNICAL_PENDING)
            check(worker.state.value.assessmentPresentation.notice == AssessmentPresentation.Notice.TECHNICAL_PENDING) { "H2D: projection check 266" }
            check(!worker.state.value.assessmentPresentation.canRevealReference) { "H2D: projection check 267" }
            check(store.load()!!.checkpoint.responses[0].assessmentEvidence == null)
            val explicit = begin()
            check(worker.cancelAssessmentProbe(worker.state.value, explicit))
            check(idle().assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.CANCELLED)
            check(receive(explicit, response).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)

            val valid = begin()
            // Navigation and another question's draft remain available during wait.
            check(apply(ReviewCoordinator.Action.Move(1)).outcome == ReviewCoordinator.Outcome.SAVED)
            check(worker.state.value.assessmentPresentation.waitingElsewhere) { "H2D: projection check 277" }
            check(worker.state.value.assessmentPresentation.question == AssessmentPresentation.Question.NO_RESPONSE) { "H2D: projection check 278" }
            check(apply(ReviewCoordinator.Action.Draft("Second")).outcome == ReviewCoordinator.Outcome.SAVED)
            check(worker.state.value.assessmentProbeRequest == valid)
            check(apply(ReviewCoordinator.Action.Finish).outcome == ReviewCoordinator.Outcome.REJECTED)
            check(worker.archive(worker.state.value))
            check(idle().outcome == ReviewCoordinator.Outcome.REJECTED)
            check(worker.state.value.assessmentProbeRequest == valid)
            val completed = receive(valid, response)
            check(completed.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            check(completed.assessmentProbeRequest == null && completed.view?.position == 1)
            check(completed.view?.response?.draft == "Second" && completed.view?.solution == null)
            check(completed.assessmentPresentation.question == AssessmentPresentation.Question.UNCONFIRMED) { "H2D: projection check 289" }
            check(completed.assessmentPresentation.notice == AssessmentPresentation.Notice.EXPERIMENTAL_RECORDED) { "H2D: projection check 290" }
            check(!completed.assessmentPresentation.waitingElsewhere) { "H2D: projection check 291" }
            val saved = requireNotNull(store.load())
            check(saved.checkpoint.responses[0].assessmentEvidence != null)
            check(saved.checkpoint.responses[0].result == ReviewController.Result.UNANSWERED)
            check(saved.checkpoint.responses[1].assessmentEvidence == null)
            check(receive(valid, response).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(store.load() == saved)
            check(apply(ReviewCoordinator.Action.Move(0)).outcome == ReviewCoordinator.Outcome.SAVED)
            val experimentalView = requireNotNull(worker.state.value.view)
            val evidence = requireNotNull(experimentalView.response.assessmentEvidence)
            val neutral = worker.state.value.assessmentPresentation
            check(neutral.question == AssessmentPresentation.Question.EXPERIMENTAL_RECORDED)
            check(!neutral.canRevealReference && neutral.notice == AssessmentPresentation.Notice.NONE)
            // All four experimental verdicts have exactly the same projection.
            for (verdict in br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Verdict.entries) {
                val changed = experimentalView.copy(response = experimentalView.response.copy(
                    assessmentEvidence = evidence.copy(verdict = verdict)))
                check(AssessmentPresentation.project(changed, false, false, null, false) == neutral)
            }
            val legacy = experimentalView.copy(response = experimentalView.response.copy(
                result = ReviewController.Result.SELF_REVIEWED, assessmentEvidence = null))
            check(AssessmentPresentation.project(legacy, false, false, null, false).let {
                it.question == AssessmentPresentation.Question.LEGACY_UNCONFIRMED && !it.canRevealReference
            })
            check(!neutral.toString().contains(evidence.requestId.toString()))
            // "Reference" alone also occurs in the safe field name
            // canRevealReference; use unique payload markers instead.
            val marker = "PRIVATE_PAYLOAD_7f2b9"
            val marked = experimentalView.copy(solution = marker + "_solution",
                feedback = marker + "_feedback", hints = listOf(marker + "_hint"),
                response = experimentalView.response.copy(draft = marker + "_draft"))
            val projected = AssessmentPresentation.project(marked, false, false, null, false)
            check(projected == neutral) { "H2D: projection depends on protected payload" }
            check(!projected.toString().contains(marker)) { "H2D: protected payload leaked" }
            check(AssessmentPresentation.View::class.java.declaredFields
                .filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) || it.isSynthetic }
                .map { it.name }.toSet() == setOf("question", "waitingElsewhere", "notice",
                    "busy", "canRevealReference")) { "H2D: projection field boundary changed" }
            check(apply(ReviewCoordinator.Action.Solution).outcome == ReviewCoordinator.Outcome.REJECTED)
            // Explicit deadline polling, with no implicit reissuance.
            apply(ReviewCoordinator.Action.Move(1))
            val expired = begin()
            clock.addAndGet(30_000L)
            check(worker.expireAssessmentProbe(expired))
            check(idle().assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.TIMED_OUT)
            check(store.load()!!.checkpoint.responses[1].assessmentEvidence == null)
            android.util.Log.i("PythotecaProbe", "REVIEW_ASSESSMENT_SPLIT_OK")
        } finally {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (worker.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            worker.closeIsolated()
            check(dir.deleteRecursively())
        }
    }

    private fun checkBoundedAssessmentDelivery(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),
            "review-worker-mailbox-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        val store = ReviewCheckpointStore(isolated)
        val pending = br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore(isolated)
        val revision = "f".repeat(40)
        val items = (1..3).map { n ->
            ReviewBank.Activity("rev-000" + n, "Synthetic " + n, listOf("aula101"),
                listOf("java"), "java", listOf("objective"), "family", 1,
                "text", "Prompt", listOf("Hint"), "Reference", "Explanation", 2,
                emptyList(), null)
        }
        val pause = java.util.concurrent.atomic.AtomicBoolean(false)
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val worker = ReviewWorker.isolatedAssessmentProbe(store, pending, clock = { 1000L }) {
            if (pause.compareAndSet(true, false)) {
                entered.countDown()
                check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
            }
        }
        fun idle(w: ReviewWorker): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy && !it.error) }
        }
        fun apply(w: ReviewWorker, action: ReviewCoordinator.Action): ReviewWorker.State {
            check(w.apply(w.state.value, action))
            return idle(w)
        }
        fun begin(w: ReviewWorker): UUID {
            check(w.beginAssessmentProbe(w.state.value, revision, items, 1))
            val state = idle(w)
            check(state.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.WAITING)
            return requireNotNull(state.assessmentProbeRequest)
        }
        val response = """{"result":"correta"}""".toByteArray(Charsets.UTF_8)
        var firstClosed = false
        try {
            check(worker.start(revision, items, ReviewSession.Purpose.RECOVERY))
            idle(worker)
            apply(worker, ReviewCoordinator.Action.Draft("First"))
            val request = begin(worker)
            pause.set(true)
            check(worker.apply(worker.state.value, ReviewCoordinator.Action.Move(1)))
            check(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
            check(!worker.receiveAssessmentProbe(UUID.randomUUID(), response))
            val mutableBytes = response.copyOf()
            check(worker.receiveAssessmentProbe(request, mutableBytes))
            mutableBytes.fill(0) // mailbox owns the bounded copy
            check(!worker.receiveAssessmentProbe(request, response))
            check(!worker.expireAssessmentProbe(request))
            check(!worker.apply(worker.state.value, ReviewCoordinator.Action.Draft("Not queued")))
            release.countDown()
            val completed = idle(worker)
            check(completed.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            check(completed.view?.position == 1 && completed.assessmentProbeRequest == null)
            val saved = requireNotNull(store.load())
            check(saved.checkpoint.responses[0].assessmentEvidence != null)
            check(saved.checkpoint.responses[0].result == ReviewController.Result.UNANSWERED)
            check(saved.checkpoint.responses[1].draft.isEmpty())
            check(completed.view?.solution == null)
            // Explicitly close the first fixture; a new owner resumes the same
            // checkpoint for the real monotonic-clock scheduler test.
            worker.closeIsolated()
            firstClosed = true
            val timed = ReviewWorker.isolatedAssessmentProbe(store, pending, timeoutMillis = 2000L)
            try {
                check(timed.resume(revision, items))
                idle(timed)
                apply(timed, ReviewCoordinator.Action.Draft("Second"))
                val expiring = begin(timed)
                val deadline = SystemClock.elapsedRealtime() + 15000
                while (timed.state.value.assessmentProbeStatus != ReviewWorker.AssessmentProbeStatus.TIMED_OUT &&
                    SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(10)
                val expired = idle(timed)
                check(expired.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.TIMED_OUT)
                check(expired.assessmentProbeRequest == null)
                check(store.load()!!.checkpoint.responses[1].assessmentEvidence == null)
                check(timed.receiveAssessmentProbe(expiring, response))
                check(idle(timed).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
                check(store.load()!!.checkpoint.responses[0] == saved.checkpoint.responses[0])
                // The deadline never automatically issues a replacement.
                check(pending.load()?.phase ==
                    br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore.Phase.CANCELLED)
            } finally {
                idle(timed)
                timed.closeIsolated()
            }
            android.util.Log.i("PythotecaProbe", "REVIEW_ASSESSMENT_MAILBOX_OK")
        } finally {
            release.countDown()
            if (!firstClosed) {
                idle(worker)
                worker.closeIsolated()
            }
            check(dir.deleteRecursively())
        }
    }

    private fun checkAssessmentRecovery(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),
            "review-worker-recovery-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        val store = ReviewCheckpointStore(isolated)
        val pending = br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore(isolated)
        val revision = "a".repeat(40)
        val items = (1..2).map { n ->
            ReviewBank.Activity("rev-000" + n, "Synthetic " + n, listOf("aula101"),
                listOf("java"), "java", listOf("objective"), "family", 1,
                "text", "Prompt", listOf("Hint"), "Reference", "Explanation", 2,
                emptyList(), null)
        }
        val workers = mutableListOf<ReviewWorker>()
        fun open(): ReviewWorker = ReviewWorker.isolatedAssessmentProbe(store, pending,
            clock = { 1000L }).also { workers.add(it) }
        fun idle(w: ReviewWorker): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            return w.state.value.also { check(!it.busy && !it.error) { "H2D recovery: idle" } }
        }
        fun close(w: ReviewWorker) {
            idle(w)
            w.closeIsolated()
            workers.remove(w)
        }
        fun apply(w: ReviewWorker, action: ReviewCoordinator.Action): ReviewWorker.State {
            check(w.apply(w.state.value, action))
            return idle(w)
        }
        fun recover(w: ReviewWorker, rubric: Int = 1): ReviewWorker.State {
            check(w.recoverAssessmentProbe(w.state.value, revision, items, rubric))
            return idle(w)
        }
        fun abandon(w: ReviewWorker): ReviewWorker.State {
            check(w.abandonRecoveredProbe(w.state.value, revision, items, 1))
            return idle(w)
        }
        try {
            val first = open()
            check(first.start(revision, items, ReviewSession.Purpose.RECOVERY))
            idle(first)
            apply(first, ReviewCoordinator.Action.Draft("First"))
            val before = requireNotNull(store.load())
            check(first.beginAssessmentProbe(first.state.value, revision, items, 1))
            val request = requireNotNull(idle(first).assessmentProbeRequest)
            val flight = requireNotNull(pending.load())
            close(first) // simulate process loss without settling the durable request
            val second = open()
            check(second.resume(revision, items))
            val resumed = idle(second)
            check(resumed.assessmentPresentation.notice == AssessmentPresentation.Notice.RECOVERY_REQUIRED)
            check(resumed.assessmentProbeRequest == null && pending.load() == flight)
            check(apply(second, ReviewCoordinator.Action.Draft("Changed")).outcome ==
                ReviewCoordinator.Outcome.REJECTED)
            check(recover(second, 2).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(pending.load() == flight && store.load() == before)
            val recovered = recover(second)
            check(recovered.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.INTERRUPTED)
            check(recovered.assessmentPresentation.question == AssessmentPresentation.Question.INTERRUPTED)
            check(recovered.assessmentProbeRequest == null && !recovered.assessmentPresentation.canRevealReference)
            val interrupted = requireNotNull(pending.load())
            check(interrupted.phase ==
                br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore.Phase.INTERRUPTED)
            check(recover(second).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.INTERRUPTED)
            check(pending.load() == interrupted)
            check(second.receiveAssessmentProbe(request, """{"result":"correta"}""".toByteArray()))
            check(idle(second).assessmentPresentation.question == AssessmentPresentation.Question.INTERRUPTED)
            check(second.beginAssessmentProbe(second.state.value, revision, items, 1))
            check(idle(second).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(apply(second, ReviewCoordinator.Action.Move(1)).assessmentPresentation.notice ==
                AssessmentPresentation.Notice.INTERRUPTED)
            check(second.state.value.assessmentPresentation.question == AssessmentPresentation.Question.NO_RESPONSE)
            check(apply(second, ReviewCoordinator.Action.Finish).outcome == ReviewCoordinator.Outcome.REJECTED)
            check(abandon(second).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.CANCELLED)
            check(pending.load()?.phase ==
                br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore.Phase.CANCELLED)
            check(store.load()!!.checkpoint.responses == before.checkpoint.responses)
            apply(second, ReviewCoordinator.Action.Move(0))
            check(second.beginAssessmentProbe(second.state.value, revision, items, 1))
            val fresh = requireNotNull(idle(second).assessmentProbeRequest)
            check(fresh != request)
            check(second.cancelAssessmentProbe(second.state.value, fresh))
            idle(second)
            close(second)

            // Simulate loss after durable preparation, before issuance.
            val cancelled = requireNotNull(pending.load())
            val unsentKey = cancelled.key.copy(attemptId = UUID.randomUUID())
            val unsent = requireNotNull(pending.replaceTerminal(cancelled, unsentKey))
            val third = open()
            check(third.resume(revision, items))
            idle(third)
            val prepared = recover(third)
            check(prepared.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.UNSENT)
            check(prepared.assessmentPresentation.question == AssessmentPresentation.Question.UNSENT)
            check(prepared.assessmentProbeRequest == null && pending.load() == unsent)
            check(abandon(third).assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.CANCELLED)
            check(apply(third, ReviewCoordinator.Action.Draft("New draft")).outcome ==
                ReviewCoordinator.Outcome.SAVED)
            check(store.load()!!.checkpoint.responses[0].assessmentEvidence == null)
            // A durable evidence write may precede slot completion. Recreate
            // this interruption window using only the disposable fixture.
            check(third.beginAssessmentProbe(third.state.value, revision, items, 1))
            val finalRequest = requireNotNull(idle(third).assessmentProbeRequest)
            val finalFlight = requireNotNull(pending.load())
            close(third)
            val finalSaved = requireNotNull(store.load())
            val identity = finalFlight.key.identity(finalRequest, finalFlight.generation)
            val candidate = requireNotNull(
                br.com.pythoteca.experimental.reader.assessment.AssessmentAcademicCommit.prepare(
                    finalFlight, identity,
                    br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Result.Academic(
                        br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Verdict.CORRECT),
                    finalSaved, revision, items, 1))
            check(br.com.pythoteca.experimental.reader.assessment.AssessmentEvidenceWriter(store, pending)
                .commit(candidate, revision, items, 1) ==
                br.com.pythoteca.experimental.reader.assessment.AssessmentEvidenceWriter.Outcome.SAVED)
            val withEvidence = requireNotNull(store.load())
            check(pending.load() == finalFlight)
            val fourth = open()
            check(fourth.resume(revision, items))
            idle(fourth)
            val completed = recover(fourth)
            check(completed.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            check(completed.assessmentPresentation.question == AssessmentPresentation.Question.EXPERIMENTAL_RECORDED)
            check(!completed.assessmentPresentation.canRevealReference && completed.assessmentProbeRequest == null)
            check(store.load() == withEvidence)
            check(pending.load()?.phase ==
                br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore.Phase.COMPLETED)
            check(completed.view?.response?.result == ReviewController.Result.UNANSWERED)
            check(completed.view?.solution == null)
            close(fourth)
            android.util.Log.i("PythotecaProbe", "REVIEW_ASSESSMENT_RECOVERY_OK")
        } finally {
            workers.toList().forEach { w ->
                val deadline = SystemClock.elapsedRealtime() + 20000
                while (w.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                    SystemClock.sleep(10)
                w.closeIsolated()
            }
            check(dir.deleteRecursively())
        }
    }

    private fun checkArchivedAssessmentTransition(context: Context) {
        val dir = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),
            "assessment-archive-transition-").toFile()
        val isolated = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = dir
        }
        val store = ReviewCheckpointStore(isolated)
        val pending = br.com.pythoteca.experimental.reader.assessment.AssessmentPendingStore(isolated)
        val worker = ReviewWorker.isolatedAssessmentProbe(store, pending, clock = { 1000L })
        val items = listOf(ReviewBank.Activity("rev-0001", "Synthetic", listOf("aula101"),
            listOf("java"), "java", listOf("objective"), "family", 1, "text",
            "Prompt", listOf("Hint"), "Reference", "Explanation", 2, emptyList(), null))
        val firstRevision = "a".repeat(40)
        val secondRevision = "b".repeat(40)
        fun idle(): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime() + 20000
            while (worker.state.value.busy && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(10)
            return worker.state.value.also { check(!it.busy) { "H2D archive: idle" } }
        }
        fun apply(action: ReviewCoordinator.Action): ReviewWorker.State {
            check(worker.apply(worker.state.value, action))
            return idle()
        }
        fun start(revision: String, purpose: ReviewSession.Purpose) {
            check(worker.start(revision, items, purpose))
            check(idle().view != null && !worker.state.value.error)
            check(apply(ReviewCoordinator.Action.Draft("Synthetic answer")).outcome ==
                ReviewCoordinator.Outcome.SAVED)
        }
        fun archive(): ReviewCheckpointCodec.Saved {
            check(apply(ReviewCoordinator.Action.Finish).outcome == ReviewCoordinator.Outcome.SAVED)
            val finished = requireNotNull(store.load())
            check(worker.archive(worker.state.value))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
            check(store.load() == null && store.loadArchived(finished.sessionId) == finished)
            return finished
        }
        fun begin(revision: String, rubric: Int): UUID {
            check(worker.beginAssessmentProbe(worker.state.value, revision, items, rubric))
            val state = idle()
            check(state.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.WAITING)
            return requireNotNull(state.assessmentProbeRequest)
        }
        try {
            start(firstRevision, ReviewSession.Purpose.RECOVERY)
            val oldRequest = begin(firstRevision, 1)
            check(worker.receiveAssessmentProbe(oldRequest, """{"result":"correta"}""".toByteArray()))
            check(idle().assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.COMPLETED)
            val terminal = requireNotNull(pending.load())
            val archived = archive()
            check(archived.checkpoint.responses.single().assessmentEvidence != null)
            check(store.history().single().summary.correct == 0)
            val completedSegment = store.transferArchived(setOf(archived.sessionId))
            check(store.loadArchived(archived.sessionId) == null)
            check(store.loadArchivedForAssessment(archived.sessionId) == archived)
            check(store.recommendationHistory().single().summary.correct == 0)
            // A fresh publication, purpose and rubric are permitted only after
            // proof against the original archive, never by comparing new content.
            start(secondRevision, ReviewSession.Purpose.DIAGNOSTIC)
            val nextRequest = begin(secondRevision, 2)
            check(nextRequest != oldRequest)
            val next = requireNotNull(pending.load())
            check(next.key.sessionId != terminal.key.sessionId && next.version > terminal.version)
            check(next.key.attemptId != terminal.key.attemptId)
            check(worker.receiveAssessmentProbe(oldRequest, """{"result":"correta"}""".toByteArray()))
            check(idle().assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.REJECTED)
            check(pending.load() == next && store.loadArchivedForAssessment(archived.sessionId) == archived)
            check(worker.cancelAssessmentProbe(worker.state.value, nextRequest))
            check(idle().assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.CANCELLED)
            val cancelled = archive()
            check(cancelled.checkpoint.responses.single().assessmentEvidence == null)
            val cancelledSegment = store.transferArchived(setOf(cancelled.sessionId))
            check(cancelledSegment != completedSegment)
            check(store.loadArchived(cancelled.sessionId) == null)
            check(store.loadArchivedForAssessment(cancelled.sessionId) == cancelled)
            start(firstRevision, ReviewSession.Purpose.RECOVERY)
            val third = begin(firstRevision, 1)
            check(third != nextRequest && third != oldRequest)
            check(worker.cancelAssessmentProbe(worker.state.value, third))
            idle()
            val thirdArchive = archive()
            val last = requireNotNull(pending.load())
            start(secondRevision, ReviewSession.Purpose.DIAGNOSTIC)
            // Integrated backup preserves the complete archived evidence, but
            // not the operational pending slot. Restore into a distinct namespace.
            val backup = java.io.ByteArrayOutputStream()
            val receipt = ReviewIntegratedBackup.export(backup, dir, store,
                ReviewNumericStore(isolated))
            val backupBytes = backup.toByteArray()
            check(ReviewIntegratedBackup.verify(backupBytes.inputStream(), dir) == receipt)
            check(ReviewIntegratedBackup.restorePair(isolated, "assessment-fixture",
                backupBytes.inputStream()) == receipt)
            val restored = requireNotNull(ReviewIntegratedBackup.openPair(isolated, "assessment-fixture"))
            check(restored.conventional.loadArchived(archived.sessionId) == null)
            check(restored.conventional.loadArchivedForAssessment(archived.sessionId) == archived)
            check(restored.conventional.loadArchivedForAssessment(cancelled.sessionId) == cancelled)
            check(restored.conventional.load() == store.load())
            check(restored.conventional.recommendationHistory().size == 3)
            check(restored.conventional.recommendationHistory().all { it.summary.correct == 0 })
            check(pending.load() == last)
            val pairRoot = File(dir, "review-pair-assessment-fixture")
            check(pairRoot.walkTopDown().none { it.name.startsWith("assessment-pending") })
            // Corrupt a disposable registered envelope, then restore its exact bytes.
            // Even a valid local target must not bypass a corrupt registered history.
            val segmentFile = File(dir, "review-active-v1-segments/$completedSegment.segment")
            val segmentBytes = segmentFile.readBytes()
            segmentFile.appendBytes(byteArrayOf(0))
            check(runCatching { store.loadArchivedForAssessment(thirdArchive.sessionId) }.isFailure)
            check(pending.load() == last)
            segmentFile.writeBytes(segmentBytes)
            check(store.loadArchivedForAssessment(archived.sessionId) == archived)
            check(store.loadArchivedForAssessment(thirdArchive.sessionId) == thirdArchive)
            // Missing local archive must fail closed; summary/absence cannot
            // authorize replacement. Delete only disposable synthetic fixture.
            check(File(dir, "review-active-v1-archive/" + thirdArchive.sessionId).delete())
            check(worker.beginAssessmentProbe(worker.state.value, secondRevision, items, 2))
            val blocked = idle()
            check(blocked.assessmentProbeStatus == ReviewWorker.AssessmentProbeStatus.RELOAD_REQUIRED)
            check(pending.load() == last && store.loadArchivedForAssessment(archived.sessionId) == archived)
            check(store.load()!!.checkpoint.responses.single().assessmentEvidence == null)
            android.util.Log.i("PythotecaProbe", "REVIEW_ASSESSMENT_ARCHIVE_OK")
        } finally {
            idle()
            worker.closeIsolated()
            check(dir.deleteRecursively())
        }
    }

    private fun checkOfflineTransportBoundary() {
        val policy = br.com.pythoteca.experimental.reader.assessment.AssessmentTransportPolicy
        val request = br.com.pythoteca.experimental.reader.assessment.AssessmentTransportPolicy.Request.fixture(
            br.com.pythoteca.experimental.reader.assessment.AssessmentContract.AcademicRequest(
                "Synthetic prompt", "Synthetic criteria", "PRIVATE_FIXTURE_MARKER"))
        check(policy.permitsEndpoint(request.endpoint) && request.method == "POST")
        check(!request.followRedirects && request.acceptEncoding == "identity")
        for (url in listOf("http://assessment.invalid/v1/evaluate",
            "https://assessment.invalid.evil.invalid/v1/evaluate",
            "https://assessment.invalid:443/v1/evaluate",
            "https://assessment.invalid/v1/evaluate?x=1",
            "https://assessment.invalid/v1/../v1/evaluate",
            "https://user@assessment.invalid/v1/evaluate")) {
            check(!policy.permitsEndpoint(url))
        }
        val original = request.body()
        check(original.toString(Charsets.UTF_8).contains("PRIVATE_FIXTURE_MARKER"))
        original.fill(0)
        check(request.body().toString(Charsets.UTF_8).contains("PRIVATE_FIXTURE_MARKER"))
        check(!request.toString().contains("PRIVATE_FIXTURE_MARKER"))

        val valid = """{"result":"correta","feedback":"PRIVATE_MODEL_MARKER"}""".toByteArray()
        val headers = listOf("Content-Type" to "application/json; charset=utf-8",
            "Content-Length" to valid.size.toString(), "Content-Encoding" to "identity")
        val academic = policy.readResponse(200, headers, valid.inputStream())
        check(academic == br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Result.Academic(
            br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Verdict.CORRECT))
        check(!academic.toString().contains("PRIVATE_MODEL_MARKER"))

        fun rejected(status: Int, metadata: List<Pair<String, String>>,
                     reason: br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure) {
            val unreadable = object : java.io.InputStream() {
                override fun read(): Int = error("H2E: rejected metadata must not read body")
            }
            check(policy.readResponse(status, metadata, unreadable) ==
                br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Result.Technical(reason))
        }
        val security = br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure.SECURITY_REJECTED
        val invalid = br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure.INVALID_RESPONSE
        rejected(302, headers, security)
        rejected(200, headers + ("Location" to "https://evil.invalid"), security)
        rejected(200, headers + ("content-length" to valid.size.toString()), security)
        rejected(200, headers.filterNot { it.first == "Content-Encoding" } +
            ("Content-Encoding" to "gzip"), security)
        rejected(200, headers + ("Transfer-Encoding" to "chunked"), security)
        rejected(200, headers + ("X-Injected" to "a\r\nb"), security)
        rejected(200, List(33) { "X-Header-$it" to "x" }, security)
        rejected(200, headers.filterNot { it.first == "Content-Type" }, invalid)
        rejected(200, headers.filterNot { it.first == "Content-Length" } +
            ("Content-Length" to "32769"), invalid)
        rejected(429, headers,
            br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure.RATE_LIMITED)
        rejected(402, headers,
            br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure.BILLING_UNKNOWN)
        rejected(401, headers,
            br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure.INVALID_CREDENTIAL)
        rejected(503, headers,
            br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Failure.IO_FAILURE)
        val invalidResult = br.com.pythoteca.experimental.reader.assessment.AssessmentContract.Result.Technical(invalid)
        check(policy.readResponse(200, headers, byteArrayOf(1).inputStream()) == invalidResult)
        check(policy.readResponse(200, headers, (valid + byteArrayOf(0)).inputStream()) == invalidResult)
        check(policy.readResponse(200, listOf("Content-Type" to "application/json"),
            """{"result":"correta","extra":"x"}""".toByteArray().inputStream()) == invalidResult)
        android.util.Log.i("PythotecaProbe", "ASSESSMENT_OFFLINE_TRANSPORT_OK")
    }
}
