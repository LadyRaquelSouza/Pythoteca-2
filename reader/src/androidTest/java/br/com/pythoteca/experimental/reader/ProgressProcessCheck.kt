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
                check(store.schema() == StudyProgress.Schema.LEGACY)
                // Seed a record exactly as the unversioned release did.
                val legacy = """{"answer":"Rascunho legado","submitted":false,"reviewed":false,"attempts":0,"correct":0}"""
                check(prefs.edit().putString("aula102:02", legacy).commit())
                check(store.load("aula102", "02").answer == "Rascunho legado")
                check(!prefs.contains("schema_version"))
                check(store.submitQuiz(lesson.id, "01", "a", false).attempts == 1)
                check(store.schema() == StudyProgress.Schema.CURRENT)
                check(prefs.getString("aula102:02", null) == legacy)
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
                check(store.schema() == StudyProgress.Schema.CURRENT)
                check(store.load("aula102", "02").answer == "Rascunho legado")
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
                for (version in listOf(2, -1, "invalid")) {
                    val edit = prefs.edit()
                    if (version is Int) edit.putInt("schema_version", version)
                    else edit.putString("schema_version", version.toString())
                    check(edit.commit())
                    val snapshot = prefs.all
                    check(store.schema() == StudyProgress.Schema.UNSUPPORTED)
                    check(store.load(lesson.id, "01") == StudyProgress.Record())
                    check(store.history(lesson.id, "01").isEmpty())
                    store.saveChapter(lesson, 0)
                    store.save(lesson.id, "01", StudyProgress.Record())
                    check(!store.saveReviewed(lesson.id, "02", StudyProgress.Record()))
                    check(!store.markReading(lesson, false))
                    check(!store.markCompleted(lesson))
                    check(!store.reopen(lesson))
                    check(runCatching { store.submitQuiz(lesson.id, "01", "a", false) }.exceptionOrNull() is java.io.IOException)
                    check(prefs.all == snapshot)
                }
                return "STUDY_PROCESS_RECOVERY_OK\nSTUDY_SCHEMA_COMPATIBILITY_OK"
            } finally {
                check(prefs.edit().clear().commit())
            }
        }
    }
}
