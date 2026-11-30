package br.com.pythoteca.experimental.reader

import android.content.Context
import android.os.Process
import br.com.pythoteca.experimental.reader.catalog.ReaderFixture

/** Test-only preferences; never clear or seed the actual study store. */
object ProgressProcessCheck {
    private const val NAME = "study_process_probe_v1"

    @JvmStatic fun run(context: Context, mode: String): String {
        val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        val store = StudyProgress(context, NAME)
        ReaderFixture(context).use { fixture ->
            val lesson = fixture.publication.studyLesson("aula101")
            if (mode == "progress-seed") {
                check(prefs.edit().clear().commit())
                check(store.submitQuiz(lesson.id, "01", "a", false).attempts == 1)
                store.save(lesson.id, "01", store.load(lesson.id, "01").copy(answer = "b", submitted = false))
                check(store.submitQuiz(lesson.id, "01", "b", true).correct == 1)
                store.saveChapter(lesson, 1)
                store.save(lesson.id, "02", StudyProgress.Record(answer = "Rascunho sintético"))
                check(store.markReading(lesson, true))
                check(store.markCompleted(lesson))
                check(prefs.edit().putString("aula999:01", "{broken").commit())
                check(store.load("aula999", "01") == StudyProgress.Record())
                check(store.hasRecoveryWarnings())
                // A confirmed write flushes earlier asynchronous changes in this same store.
                check(prefs.edit().putInt("probe_pid", Process.myPid()).commit())
                return "STUDY_PROCESS_SEED_OK"
            }
            check(mode == "progress-verify")
            try {
                val oldPid = prefs.getInt("probe_pid", -1)
                check(oldPid > 0 && oldPid != Process.myPid()) { "Expected distinct reader processes" }
                check(store.load(lesson.id, "01") == StudyProgress.Record(answer = "b", submitted = true, attempts = 2, correct = 1))
                val events = store.history(lesson.id, "01")
                check(events.size == 2 && events[0].answer == "a" && !events[0].correct &&
                    events[1].answer == "b" && events[1].correct && events.all { it.timestamp > 0 })
                check(store.load(lesson.id, "02") == StudyProgress.Record(answer = "Rascunho sintético"))
                val status = store.status(lesson)
                check(status.chapter == 1 && status.readingDone && status.completed &&
                    status.essentialDone == 1 && status.essentialTotal == 1)
                // Check the quarantine before reading the damaged value again.
                check(store.hasRecoveryWarnings())
                check(prefs.getString("invalid:aula999:01", null) == "{broken")
                check(store.load("aula999", "01") == StudyProgress.Record())
                check(store.load("aula102", "01") == StudyProgress.Record())
                return "STUDY_PROCESS_RECOVERY_OK"
            } finally {
                check(prefs.edit().clear().commit())
            }
        }
    }
}
