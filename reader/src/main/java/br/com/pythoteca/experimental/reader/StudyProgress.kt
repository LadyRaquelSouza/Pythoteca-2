package br.com.pythoteca.experimental.reader

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import br.com.pythoteca.experimental.reader.catalog.StudyLesson

/** Private local progress, independent of navigation mode. One record per stable ID pair. */
internal class StudyProgress(context: Context, name: String = "study_progress_v1") {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    data class Record(
        val answer: String = "", val submitted: Boolean = false,
        val reviewed: Boolean = false, val attempts: Int = 0, val correct: Int = 0
    )

    data class LessonStatus(val chapter: Int, val essentialDone: Int, val essentialTotal: Int,
        val readingDone: Boolean, val completed: Boolean)

    private fun lessonKey(id: String, field: String) = "lesson:$id:$field"

    fun chapter(lesson: StudyLesson): Int =
        prefs.getInt(lessonKey(lesson.id, "chapter"), 0).coerceIn(0, lesson.chapters.lastIndex)

    fun saveChapter(lesson: StudyLesson, index: Int) {
        require(index in lesson.chapters.indices)
        prefs.edit().putInt(lessonKey(lesson.id, "chapter"), index).apply()
    }

    fun status(lesson: StudyLesson): LessonStatus {
        val essentials = lesson.exercises.filter { it.required }
        val done = essentials.count { exercise ->
            val record = load(lesson.id, exercise.id)
            when (exercise.mode) {
                StudyLesson.Mode.QUIZ -> record.submitted && record.answer == exercise.answer
                StudyLesson.Mode.TEXT -> record.reviewed && record.answer.isNotBlank()
            }
        }
        val reading = prefs.getBoolean(lessonKey(lesson.id, "reading"), false)
        val completed = reading && done == essentials.size &&
            prefs.getBoolean(lessonKey(lesson.id, "completed"), false)
        return LessonStatus(chapter(lesson), done, essentials.size, reading, completed)
    }

    fun markReading(lesson: StudyLesson, value: Boolean) {
        val edit = prefs.edit().putBoolean(lessonKey(lesson.id, "reading"), value)
        if (!value) edit.putBoolean(lessonKey(lesson.id, "completed"), false)
        edit.apply()
    }

    fun markCompleted(lesson: StudyLesson): Boolean {
        val state = status(lesson)
        if (!state.readingDone || state.essentialDone != state.essentialTotal) return false
        prefs.edit().putBoolean(lessonKey(lesson.id, "completed"), true).apply()
        return true
    }

    fun reopen(lesson: StudyLesson) {
        prefs.edit().putBoolean(lessonKey(lesson.id, "completed"), false).apply()
    }

    private fun key(lesson: String, exercise: String) = "$lesson:$exercise"

    fun load(lesson: String, exercise: String): Record {
        val raw = prefs.getString(key(lesson, exercise), null) ?: return Record()
        val json = JSONObject(raw)
        return Record(json.getString("answer"), json.getBoolean("submitted"),
            json.getBoolean("reviewed"), json.getInt("attempts"), json.getInt("correct"))
    }

    fun save(lesson: String, exercise: String, value: Record) {
        val json = JSONObject().put("answer", value.answer).put("submitted", value.submitted)
            .put("reviewed", value.reviewed).put("attempts", value.attempts).put("correct", value.correct)
        val edit = prefs.edit().putString(key(lesson, exercise), json.toString())
        val prior = load(lesson, exercise)
        if ((prior.submitted && (!value.submitted || prior.answer != value.answer)) ||
            (prior.reviewed && (!value.reviewed || prior.answer != value.answer))) {
            edit.putBoolean(lessonKey(lesson, "completed"), false)
        }
        edit.apply()
    }
}
