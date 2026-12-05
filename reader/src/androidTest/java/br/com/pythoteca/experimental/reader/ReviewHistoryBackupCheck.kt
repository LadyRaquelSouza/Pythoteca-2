package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import br.com.pythoteca.experimental.reader.catalog.ReviewBank
import java.io.*
import java.util.UUID

internal object ReviewHistoryBackupCheck {
    fun run(context: Context) {
        val name = "review-export-" + UUID.randomUUID()
        val root = context.noBackupFilesDir
        val dir = File(root,"$name-archive")
        val store = ReviewCheckpointStore(context,name,ReviewCheckpointStore.ArchiveBudget(sessions=1))
        val revision = "a".repeat(40)
        val item = ReviewBank.Activity("rev-0001","Sintética",listOf("aula101"),
            listOf("arquitetura"),"arquitetura",listOf("Objetivo"),"teste",1,
            "quiz","Escolha",emptyList(),"Referência","Explicação",2,
            listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),"b")
        val items = listOf(item)
        val purpose = ReviewSession.Purpose.RECOVERY
        fun export(): Pair<ByteArray,ReviewHistoryBackup.Receipt> {
            val out = ByteArrayOutputStream()
            val receipt = store.exportTo(out)
            val bytes = out.toByteArray()
            check(ReviewHistoryBackup.verify(ByteArrayInputStream(bytes)) == receipt)
            return bytes to receipt
        }
        try {
            check(export().second.archived == 0 && !export().second.hasActive)
            val first = ReviewCoordinator.start(store,revision,items,purpose)
            check(first.apply(ReviewCoordinator.Action.Draft("a")) == ReviewCoordinator.Outcome.SAVED)
            check(first.apply(ReviewCoordinator.Action.Submit) == ReviewCoordinator.Outcome.SAVED)
            check(first.apply(ReviewCoordinator.Action.Retry) == ReviewCoordinator.Outcome.SAVED)
            check(first.apply(ReviewCoordinator.Action.Draft("b")) == ReviewCoordinator.Outcome.SAVED)
            check(first.apply(ReviewCoordinator.Action.Submit) == ReviewCoordinator.Outcome.SAVED)
            check(first.apply(ReviewCoordinator.Action.Finish) == ReviewCoordinator.Outcome.SAVED)
            val saved = requireNotNull(store.load())
            check(store.capacity().canArchiveActive)
            check(dir.mkdirs())
            File(dir,saved.sessionId).writeBytes(ReviewCheckpointCodec.encode(saved))
            check(export().second.let { it.archived == 0 && it.hasActive })
            check(store.capacity().canArchiveActive)
            check(first.archive() == ReviewCoordinator.Outcome.SAVED)
            val second = ReviewCoordinator.start(store,revision,items,purpose)
            check(second.apply(ReviewCoordinator.Action.Finish) == ReviewCoordinator.Outcome.SAVED)
            val pending = requireNotNull(store.load())
            check(!store.capacity().canArchiveActive && store.capacity().activeFinished)
            check(second.archive() == ReviewCoordinator.Outcome.ARCHIVE_FULL)
            val segment = ByteArrayOutputStream()
            val segmentReceipt = store.exportSegment(setOf(saved.sessionId),segment)
            val segmentBytes = segment.toByteArray()
            check(segmentReceipt.archived == 1 && !segmentReceipt.hasActive)
            check(ReviewHistoryBackup.verify(ByteArrayInputStream(segmentBytes)) == segmentReceipt)
            check(ReviewHistoryBackup.segmentHistory(ByteArrayInputStream(segmentBytes)) ==
                listOf(ReviewHistory.entry(saved)))
            check(runCatching { ReviewHistoryBackup.segmentHistory(
                ByteArrayInputStream(segmentBytes.copyOf(segmentBytes.size-1))) }.isFailure)
            check(runCatching { store.exportSegment(setOf(pending.sessionId),ByteArrayOutputStream()) }.isFailure)
            check(runCatching { store.exportSegment(emptySet(),ByteArrayOutputStream()) }.isFailure)
            check(store.load() == pending && store.loadArchived(saved.sessionId) == saved)
            val unified = store.unifiedHistory(listOf({ ByteArrayInputStream(segmentBytes) },
                { ByteArrayInputStream(segmentBytes) }))
            check(unified.entries == store.history() && unified.duplicates == 2)
            val evidence = ReviewEvidence.consolidate(unified.entries,revision)
            check(evidence.profile(item.id(),purpose).let { it.correct == 1 && it.priorErrors == 1 })
            val different = saved.copy(checkpoint=saved.checkpoint.copy(responses=
                saved.checkpoint.responses.map { it.copy(draft="a") }))
            val conflict = ByteArrayOutputStream()
            ReviewHistoryBackup.write(conflict,1,null) { different }
            check(runCatching { store.unifiedHistory(listOf({
                ByteArrayInputStream(conflict.toByteArray()) })) }.isFailure)
            check(runCatching { store.unifiedHistory(listOf({
                ByteArrayInputStream(segmentBytes.copyOf(segmentBytes.size-1)) })) }.isFailure)
            val extra = pending.copy(sessionId=UUID.randomUUID().toString())
            val external = ByteArrayOutputStream()
            ReviewHistoryBackup.write(external,1,null) { extra }
            val combined = store.unifiedHistory(listOf({ ByteArrayInputStream(external.toByteArray()) }))
            check(combined.entries.size == 2 && combined.duplicates == 0)
            check(store.history().size == 1 && store.load() == pending)
            val registryName = name + "-registry"
            val registryRoot = File(root,"$registryName-segments")
            val registryStore = ReviewCheckpointStore(context,registryName)
            val worker = ReviewWorker.isolated(registryStore)
            try {
                val id = registryStore.registerSegment(ByteArrayInputStream(segmentBytes))
                check(registryStore.registerSegment(ByteArrayInputStream(segmentBytes)) == id)
                val reopenedRegistry = ReviewCheckpointStore(context,registryName)
                check(reopenedRegistry.registeredSegments() == listOf(id))
                check(reopenedRegistry.recommendationHistory() == listOf(ReviewHistory.entry(saved)))
                check(runCatching { reopenedRegistry.registerSegment(
                    ByteArrayInputStream(conflict.toByteArray())) }.isFailure)
                check(reopenedRegistry.registeredSegments() == listOf(id))
                fun idle(): ReviewWorker.State {
                    val deadline = android.os.SystemClock.elapsedRealtime()+20000
                    while (worker.state.value.busy && android.os.SystemClock.elapsedRealtime()<deadline)
                        android.os.SystemClock.sleep(10)
                    return worker.state.value.also { check(!it.busy && !it.error) }
                }
                val modules = setOf("aula101")
                val request = ReviewSession.Request(limit=1)
                check(worker.startRecommended(idle(),revision,items,modules,modules,request))
                check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.ROUND_EXHAUSTED)
                check(registryStore.load() == null)
                check(File(registryRoot,"$id.segment").delete())
                check(runCatching { reopenedRegistry.recommendationHistory() }.isFailure)
                check(worker.startRecommended(idle(),revision,items,modules,modules,request))
                check(idle().recommendationStatus == ReviewWorker.RecommendationStatus.HISTORY_UNAVAILABLE)
                check(registryStore.load() == null)
            } finally {
                if (!worker.state.value.busy) worker.closeIsolated()
                registryRoot.deleteRecursively()
            }
            val (bytes,receipt) = export()
            check(runCatching { ReviewHistoryBackup.segmentHistory(ByteArrayInputStream(bytes)) }.isFailure)
            check(receipt.archived == 1 && receipt.hasActive)
            check(export().first.contentEquals(bytes))
            val stagingRoot = File(root,"$name-staging")
            check(stagingRoot.mkdir())
            try {
                ReviewRestoreStage.prepare(stagingRoot,ByteArrayInputStream(bytes)).use { stage ->
                    check(stage.receipt == receipt && stage.verify() == receipt)
                    check(!store.restore(stage))
                    val restoredName = name + "-copy"
                    val restored = ReviewCheckpointStore(context,restoredName)
                    val reopened = ReviewCheckpointStore(context,restoredName)
                    val restoredRoot = File(root,"$restoredName-restored")
                    try {
                        val limited = ReviewCheckpointStore(context,restoredName,
                            ReviewCheckpointStore.ArchiveBudget(bytes=1))
                        check(runCatching { limited.restore(stage) }.isFailure)
                        check(!restoredRoot.exists() && reopened.load() == null)
                        check(restored.restore(stage))
                        check(reopened.load() == pending && reopened.loadArchived(saved.sessionId) == saved)
                        val recovered = ByteArrayOutputStream()
                        check(reopened.exportTo(recovered) == receipt)
                        check(recovered.toByteArray().contentEquals(bytes))
                        check(!reopened.restore(stage))
                        val coordinator = requireNotNull(ReviewCoordinator.resume(reopened,revision,items))
                        check(coordinator.archive() == ReviewCoordinator.Outcome.SAVED)
                        check(restored.load() == null && restored.history().size == 2)
                        val next = ReviewCoordinator.start(restored,revision,items,purpose)
                        check(next.view().response.result == ReviewController.Result.UNANSWERED)
                        check(reopened.load()?.sessionId == next.view().sessionId)
                    } finally { restoredRoot.deleteRecursively() }
                    check(store.load() == pending && store.loadArchived(saved.sessionId) == saved)
                    val staged = stagingRoot.listFiles()!!.single()
                    File(staged,"active").writeBytes(byteArrayOf(1,2,3))
                    check(runCatching { stage.verify() }.isFailure)
                }
                check(stagingRoot.listFiles()!!.isEmpty())
                check(runCatching {
                    ReviewRestoreStage.prepare(stagingRoot,ByteArrayInputStream(bytes.copyOf(bytes.size-1))).close()
                }.isFailure)
                check(stagingRoot.listFiles()!!.isEmpty())
                check(store.load() == pending && store.loadArchived(saved.sessionId) == saved)
            } finally { stagingRoot.deleteRecursively() }
            check(store.load() == pending && store.loadArchived(saved.sessionId) == saved)
            for (bad in listOf(bytes.copyOf(bytes.size-1),bytes+byteArrayOf(0),
                bytes.copyOf().also { it[30]=(it[30].toInt() xor 1).toByte() })) {
                check(runCatching { ReviewHistoryBackup.verify(ByteArrayInputStream(bad)) }.isFailure)
            }
            // Simulate copy/manifest committed before redundant archive deletion.
            val transferRoot = File(root,"$name-segments")
            val transferred = store.registerSegment(ByteArrayInputStream(segmentBytes))
            val before = store.recommendationHistory()
            val manifest = File(transferRoot,"manifest")
            val manifestBytes = manifest.readBytes()
            check(manifest.readText().startsWith("PYTHSEG2\n"))
            manifest.writeBytes(manifestBytes.copyOf().also { it[it.lastIndex-1] =
                (it[it.lastIndex-1].toInt() xor 1).toByte() })
            check(runCatching { store.releaseRedundant(transferred,setOf(saved.sessionId)) }.isFailure)
            check(store.loadArchived(saved.sessionId) == saved)
            manifest.writeBytes(manifestBytes)
            check(runCatching { store.exportTo(ByteArrayOutputStream()) }.isFailure)
            check(runCatching { store.releaseRedundant(transferred,setOf(pending.sessionId)) }.isFailure)
            val moved = store.transferArchived(setOf(saved.sessionId))
            check(moved == transferred)
            check(store.archiveUsage().sessions == 0 && store.loadArchived(saved.sessionId) == null)
            check(store.recommendationHistory() == before)
            val complete = ByteArrayOutputStream()
            val setReceipt = store.exportSet(complete)
            val setBytes = complete.toByteArray()
            check(setReceipt.segments == listOf(moved) && setReceipt.local.hasActive &&
                setReceipt.local.archived == 0)
            check(ReviewBackupSet.verify(ByteArrayInputStream(setBytes),root) == setReceipt)
            val extracted = java.nio.file.Files.createTempDirectory(root.toPath(),"review-set-test-").toFile()
            try {
                check(ReviewBackupSet.extract(ByteArrayInputStream(setBytes),extracted) == setReceipt)
                check(File(extracted,"$moved.segment").readBytes().contentEquals(segmentBytes))
                ReviewRestoreStage.prepare(extracted,File(extracted,"local").inputStream().let { input ->
                    // Small synthetic fixture only; production extraction streams to disk.
                    input.use { ByteArrayInputStream(it.readBytes()) }
                }).use { stage -> check(stage.receipt == setReceipt.local) }
            } finally { extracted.deleteRecursively() }
            val again = ByteArrayOutputStream()
            check(store.exportSet(again) == setReceipt && again.toByteArray().contentEquals(setBytes))
            for (bad in listOf(setBytes.copyOf(setBytes.size-1),setBytes+byteArrayOf(0),
                setBytes.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() })) {
                check(runCatching { ReviewBackupSet.verify(ByteArrayInputStream(bad),root) }.isFailure)
            }
            val setName = name + "-set"
            val setRoot = File(root,"$setName-restored")
            val setStore = ReviewCheckpointStore(context,setName)
            val reopenedSet = ReviewCheckpointStore(context,setName)
            try {
                check(!store.restoreSet(ByteArrayInputStream(setBytes)))
                check(runCatching { setStore.restoreSet(ByteArrayInputStream(
                    setBytes.copyOf(setBytes.size-1))) }.isFailure)
                check(!setRoot.exists() && setStore.load() == null)
                check(setStore.restoreSet(ByteArrayInputStream(setBytes)))
                check(reopenedSet.load() == pending && reopenedSet.recommendationHistory() == before)
                check(reopenedSet.registeredSegments() == listOf(moved))
                val occupancy = reopenedSet.storageStatus()
                check(occupancy.uniqueSessions == 1 && occupancy.local.sessions == 0 &&
                    occupancy.registeredSegments == 1 && occupancy.segmentBytes == segmentBytes.size.toLong() &&
                    occupancy.belowGlobalSessionLimit)
                val roundtrip = ByteArrayOutputStream()
                check(reopenedSet.exportSet(roundtrip) == setReceipt)
                check(roundtrip.toByteArray().contentEquals(setBytes))
                check(!reopenedSet.restoreSet(ByteArrayInputStream(setBytes)))
                val resumed = requireNotNull(ReviewCoordinator.resume(reopenedSet,revision,items))
                check(resumed.archive() == ReviewCoordinator.Outcome.SAVED)
                check(setStore.load() == null && setStore.recommendationHistory().size == 2)
                ReviewCoordinator.start(setStore,revision,items,purpose)
                check(reopenedSet.load() != null)
                check(File(setRoot,"segments/$moved.segment").delete())
                check(runCatching { reopenedSet.recommendationHistory() }.isFailure)
                check(File(setRoot,"segments").deleteRecursively())
                check(runCatching { reopenedSet.recommendationHistory() }.isFailure)
                check(runCatching { reopenedSet.storageStatus() }.isFailure)
            } finally { setRoot.deleteRecursively() }
            check(store.load() == pending && store.recommendationHistory() == before)
            check(store.releaseRedundant(moved,setOf(saved.sessionId)) == 0)
            check(second.archive() == ReviewCoordinator.Outcome.SAVED)
            check(store.load() == null && store.recommendationHistory().size == 2)
            check(ReviewCheckpointStore(context,name).recommendationHistory() == store.recommendationHistory())
            val third = ReviewCoordinator.start(store,revision,items,purpose)
            check(third.view().response.result == ReviewController.Result.UNANSWERED)
            val damaged = File(dir,pending.sessionId)
            damaged.writeBytes(byteArrayOf(1,2,3))
            check(runCatching { export() }.isFailure)
            check(store.load()?.sessionId == third.view().sessionId && damaged.readBytes().contentEquals(byteArrayOf(1,2,3)))
            android.util.Log.i("PythotecaProbe","REVIEW_HISTORY_BACKUP_OK")
        } finally {
            AtomicFile(File(root,name)).delete()
            dir.deleteRecursively()
            File(root,"$name-segments").deleteRecursively()
        }
    }
}
