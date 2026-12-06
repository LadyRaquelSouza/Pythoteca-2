package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.catalog.ReaderFixture

object ProgressBackupCheck {
    @JvmStatic fun run(context: Context) {
        ReviewSessionCheck.run()
        ReviewControllerCheck.run()
        AssessmentContractCheck.run()
        AssessmentPendingStoreCheck.run(context)
        ReviewCheckpointStoreCheck.run(context)
        ReviewCoordinatorCheck.run(context)
        ReviewWorkerCheck.run(context)
        ReviewArchiveCheck.run(context)
        ReviewEvidenceCheck.run()
        ReviewRecommendationCheck.run()
        ReviewAdaptiveWorkerCheck.run(context)
        ReviewRetryCheck.run(context)
        ReviewIdentityCheck.run()
        ReviewContinuingCheck.run()
        ReviewHistoryBackupCheck.run(context)
        ReviewNumericCheck.run()
        ReviewNumericStoreCheck.run(context)
        ReviewNumericWorkerCheck.run(context)
        val ids = GuidedTrail.orderedIds
        check(ids.size == 45 && ids.toSet().size == 45)
        check(GuidedTrail.stages.map { it.ids.size } == listOf(6,7,8,7,7,6,4))
        check(ids.take(6) == listOf("aula101","aula401","aula402","aula201","aula501","aula601"))
        val available = ids.toSet()
        val completion = ids.associateWith { false }.toMutableMap()
        completion["aula401"] = true
        check(GuidedTrail.plan(available, completion).next?.id == "aula101")
        completion["aula101"] = true
        check(GuidedTrail.plan(available, completion).next?.id == "aula402")
        check(GuidedTrail.plan(available - "aula402", completion).next?.state == GuidedTrail.State.UNAVAILABLE)
        completion.remove("aula402")
        check(GuidedTrail.plan(available, completion).next?.state == GuidedTrail.State.UNKNOWN)
        check(GuidedTrail.plan(available, ids.associateWith { true }).finished)
        val sourceName = "study_backup_source_probe"
        val targetName = "study_backup_target_probe"
        val sourcePrefs = context.getSharedPreferences(sourceName, Context.MODE_PRIVATE)
        val targetPrefs = context.getSharedPreferences(targetName, Context.MODE_PRIVATE)
        check(sourcePrefs.edit().clear().commit())
        check(targetPrefs.edit().clear().commit())
        try {
            ReaderFixture(context).use { fixture ->
                val lesson = fixture.publication.studyLesson("aula101")
                val source = StudyProgress(context, sourceName)
                val target = StudyProgress(context, targetName)
                source.submitQuiz(lesson.id, "01", "a", false)
                source.save(lesson.id, "01", source.load(lesson.id, "01").copy(answer = "b", submitted = false))
                source.submitQuiz(lesson.id, "01", "b", true)
                val draft = StudyProgress.Record(answer = "Revisão: ação e memória 🐍", reviewed = true)
                check(source.saveReviewed(lesson.id, "02", draft))
                source.saveChapter(lesson, 1)
                check(source.markReading(lesson, true))
                check(source.markCompleted(lesson))
                check(sourcePrefs.edit().putString("invalid:aula999:01", "{broken").commit())
                val bytes = source.exportBackup()
                check(source.exportBackup().contentEquals(bytes))
                check(target.isEmptyForRestore())
                val file = java.io.File.createTempFile("progress-probe", ".pythprg", context.cacheDir)
                try {
                    file.outputStream().use { it.write(bytes) }
                    check(file.inputStream().use { ProgressBackup.readBounded(it) }.contentEquals(bytes))
                } finally {
                    check(file.delete())
                }
                val oversized = object : java.io.InputStream() {
                    private var remaining = ProgressBackup.MAX_BYTES + 1
                    override fun read(): Int = if (remaining-- > 0) 0 else -1
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (remaining <= 0) return -1
                        val n = minOf(len, remaining)
                        java.util.Arrays.fill(b, off, off + n, 0.toByte())
                        remaining -= n
                        return n
                    }
                }
                check(runCatching { ProgressBackup.readBounded(oversized) }.isFailure)
                check(runCatching { target.restoreIntoEmpty(bytes.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }) }.isFailure)
                check(runCatching { target.restoreIntoEmpty(bytes.copyOf(bytes.size - 1)) }.isFailure)
                check(runCatching { target.restoreIntoEmpty(ProgressBackup.encode(mapOf("aula999:01" to "{broken"))) }.isFailure)
                check(runCatching { ProgressBackup.encode(mapOf("unknown" to true)) }.isFailure)
                check(targetPrefs.all.isEmpty())
                check(target.restoreIntoEmpty(bytes))
                check(!target.isEmptyForRestore())
                check(target.schema() == StudyProgress.Schema.CURRENT)
                check(target.load(lesson.id, "01") == source.load(lesson.id, "01"))
                check(target.history(lesson.id, "01") == source.history(lesson.id, "01"))
                check(target.load(lesson.id, "02") == draft)
                check(target.status(lesson) == source.status(lesson))
                check(target.hasRecoveryWarnings())
                check(targetPrefs.getString("invalid:aula999:01", null) == "{broken")
                check(target.exportBackup().contentEquals(bytes))
                val before = targetPrefs.all
                check(!target.restoreIntoEmpty(bytes))
                check(targetPrefs.all == before)
                check(sourcePrefs.edit().putString("aula999:01", "{broken").commit())
                check(runCatching { source.exportBackup() }.isFailure)
            }
        } finally {
            check(sourcePrefs.edit().clear().commit())
            check(targetPrefs.edit().clear().commit())
        }
    }
}
