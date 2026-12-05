package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.File
import java.util.UUID

internal object ReviewArchiveCheck {
    fun run(context: Context) {
        val name = "review-archive-" + UUID.randomUUID()
        val root = context.noBackupFilesDir
        val active = AtomicFile(File(root,name))
        val directory = File(root,"$name-archive")
        val store = ReviewCheckpointStore(context,name)
        val revision = "a".repeat(40)
        val item = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",listOf("Pista"),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val items = listOf(item)
        val worker = ReviewWorker.isolated(store)
        fun idle(): ReviewWorker.State {
            val deadline = SystemClock.elapsedRealtime()+20000
            while (worker.state.value.busy && SystemClock.elapsedRealtime()<deadline) SystemClock.sleep(10)
            return worker.state.value.also { check(!it.busy && !it.error) }
        }
        fun apply(action: ReviewCoordinator.Action) {
            check(worker.apply(idle(),action))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
        }
        try {
            check(worker.start(revision,items,ReviewSession.Purpose.RECOVERY))
            val initial = idle()
            val firstId = requireNotNull(initial.view).sessionId
            check(worker.archive(initial))
            check(idle().outcome == ReviewCoordinator.Outcome.REJECTED)
            check(store.loadArchived(firstId) == null)
            check(store.load()?.sessionId == firstId)
            apply(ReviewCoordinator.Action.Draft("b"))
            apply(ReviewCoordinator.Action.Submit)
            apply(ReviewCoordinator.Action.Finish)
            val completed = requireNotNull(store.load())
            val completedState = idle()
            // Simulate an interruption after the archive copy, before active removal.
            check(directory.mkdirs())
            val archivedFile = File(directory,firstId)
            archivedFile.writeBytes(ReviewCheckpointCodec.encode(completed))
            check(worker.archive(completedState))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED && idle().view == null)
            check(store.load() == null && store.loadArchived(firstId) == completed)
            check(store.archive(completed))
            check(!worker.archive(completedState))
            check(worker.start(revision,items,ReviewSession.Purpose.DIAGNOSTIC))
            val secondId = requireNotNull(idle().view).sessionId
            check(secondId != firstId)
            check(!store.archive(completed))
            check(store.load()?.sessionId == secondId)
            apply(ReviewCoordinator.Action.Finish)
            val second = requireNotNull(store.load())
            val target = File(directory,secondId)
            target.writeBytes(byteArrayOf(1,2,3))
            check(worker.archive(idle()))
            check(idle().outcome == ReviewCoordinator.Outcome.RELOAD_REQUIRED)
            check(store.load() == second)
            check(target.readBytes().contentEquals(byteArrayOf(1,2,3)))
            // Remove only test damage and recover through the normal resume path.
            check(target.delete())
            check(worker.resume(revision,items))
            check(idle().view?.finished == true)
            check(worker.archive(idle()))
            check(idle().outcome == ReviewCoordinator.Outcome.SAVED)
            check(store.load() == null && store.loadArchived(secondId) == second)
            check(store.loadArchived(firstId) == completed)
            check(completed.createdAt > 0 && completed.finishedAt >= completed.createdAt)
            check(second.createdAt > 0 && second.finishedAt >= second.createdAt)
            val cold = store.historyRead()
            check(cold.decoded == 2 && cold.reused == 0)
            val history = cold.entries
            val warm = store.historyRead()
            check(warm.entries == history && warm.decoded == 0 && warm.reused == 2)
            check(warm.usage == store.archiveUsage())
            check(history.size == 2 && history.map { it.sessionId }.toSet() == setOf(firstId,secondId))
            check(history == history.sortedWith(compareByDescending<ReviewHistory.Entry> { it.finishedAt }.thenBy { it.sessionId }))
            val firstEntry = history.single { it.sessionId == firstId }
            check(firstEntry.purpose == ReviewSession.Purpose.RECOVERY)
            check(firstEntry.summary == ReviewController.Summary(1,0,1,0,0,0))
            check(firstEntry.observations.single().activityId == item.id())
            check(history.single { it.sessionId == secondId }.summary.unanswered == 1)
            // Reconstruct the exact v1 envelope from v2 with the timestamp fields removed.
            val legacyRecord = completed.copy(checkpoint=completed.checkpoint.copy(activityDigests=emptyList()))
            val v2 = ReviewCheckpointCodec.encode(legacyRecord)
            val oldPayload = v2.copyOfRange(0,12) + v2.copyOfRange(28,v2.size-32)
            oldPayload[11] = 1
            val legacy = oldPayload + java.security.MessageDigest.getInstance("SHA-256").digest(oldPayload)
            check(ReviewCheckpointCodec.decode(legacy) == legacyRecord.copy(createdAt=0,finishedAt=0))
            check(runCatching { ReviewCheckpointCodec.encode(completed.copy(finishedAt=completed.createdAt-1)) }.isFailure || completed.createdAt == 1L)
            val original = target.readBytes()
            val timestamp = target.lastModified()
            val damaged = original.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }
            target.writeBytes(damaged)
            check(target.setLastModified(timestamp))
            check(runCatching { store.history() }.isFailure)
            check(target.readBytes().contentEquals(damaged))
            target.writeBytes(ReviewCheckpointCodec.encode(second))
            val rebuilt = store.historyRead()
            check(rebuilt.entries == history && rebuilt.decoded == 2 && rebuilt.reused == 0)
            check(runCatching { store.loadArchived("../bad") }.isFailure)
            check(store.archiveUsage().sessions == 2)
            check(store.archiveUsage().bytes == archivedFile.length() + target.length())
            val limited = ReviewCheckpointStore(context,name,
                ReviewCheckpointStore.ArchiveBudget(sessions=2))
            val third = ReviewCoordinator.start(limited,revision,items,ReviewSession.Purpose.RECOVERY)
            check(third.apply(ReviewCoordinator.Action.Finish) == ReviewCoordinator.Outcome.SAVED)
            val thirdSaved = requireNotNull(limited.load())
            check(third.archive() == ReviewCoordinator.Outcome.ARCHIVE_FULL)
            check(third.view().finished && !third.view().requiresReload)
            check(limited.load() == thirdSaved && limited.history() == history)
            val byteLimited = ReviewCheckpointStore(context,name,
                ReviewCheckpointStore.ArchiveBudget(bytes=store.archiveUsage().bytes))
            val recovered = requireNotNull(ReviewCoordinator.resume(byteLimited,revision,items))
            check(recovered.archive() == ReviewCoordinator.Outcome.ARCHIVE_FULL)
            check(byteLimited.load() == thirdSaved)
            check(store.archive(thirdSaved))
            check(store.load() == null)
            val incremental = store.historyRead()
            check(incremental.entries.size == 3 && incremental.decoded == 1 && incremental.reused == 2)
            check(store.loadArchived(firstId) == completed && store.loadArchived(secondId) == second)
            check(runCatching { limited.history() }.isFailure)
            check(limited.loadArchived(firstId) == completed)
            android.util.Log.i("PythotecaProbe","REVIEW_ARCHIVE_OK")
        } finally {
            if (!worker.state.value.busy) worker.closeIsolated()
            active.delete()
            directory.deleteRecursively()
        }
    }
}
