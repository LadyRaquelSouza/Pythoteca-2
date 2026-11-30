package br.com.pythoteca.experimental.reader

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** Private local progress, independent of navigation mode. One record per stable ID pair. */
internal class StudyProgress(context: Context, name: String = "study_progress_v1") {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    data class Record(
        val answer: String = "", val submitted: Boolean = false,
        val reviewed: Boolean = false, val attempts: Int = 0, val correct: Int = 0
    )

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
        prefs.edit().putString(key(lesson, exercise), json.toString()).apply()
    }
}
