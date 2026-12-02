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
            check(runCatching { store.loadArchived("../bad") }.isFailure)
            android.util.Log.i("PythotecaProbe","REVIEW_ARCHIVE_OK")
        } finally {
            if (!worker.state.value.busy) worker.closeIsolated()
            active.delete()
            directory.deleteRecursively()
        }
    }
}
