package br.com.pythoteca.experimental.reader

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import org.json.JSONArray
import br.com.pythoteca.experimental.reader.catalog.StudyLesson

/** Private local progress, independent of navigation mode. One record per stable ID pair. */
internal class StudyProgress(context: Context, name: String = "study_progress_v1") {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    // Unmarked legacy stores already use the v1 record layout. Adoption is non-destructive.
    enum class Schema { LEGACY, CURRENT, UNSUPPORTED }

    fun schema(): Schema = try {
        if (!prefs.contains("schema_version")) Schema.LEGACY
        else if (prefs.getInt("schema_version", -1) == 1) Schema.CURRENT
        else Schema.UNSUPPORTED
    } catch (_: ClassCastException) { Schema.UNSUPPORTED }

    private fun writable(): Boolean = schema() != Schema.UNSUPPORTED

    private fun editor(): SharedPreferences.Editor {
        check(writable()) { "Unsupported progress schema" }
        return prefs.edit().putInt("schema_version", 1)
    }

    data class Record(
        val answer: String = "", val submitted: Boolean = false,
        val reviewed: Boolean = false, val attempts: Int = 0, val correct: Int = 0
    )

    data class LessonStatus(val chapter: Int, val essentialDone: Int, val essentialTotal: Int,
        val readingDone: Boolean, val completed: Boolean)

    // Force a new disk generation even when retrying values already changed in memory.
    private fun confirm(edit: SharedPreferences.Editor): Boolean =
        edit.putString("write_receipt", java.util.UUID.randomUUID().toString()).commit()

    // Preserve the first invalid value per key, without logging student answers.
    private fun <T> read(key: String, fallback: T, decode: (String) -> T): T {
        return try {
            if (!writable()) return fallback
            val raw = prefs.getString(key, null) ?: return fallback
            decode(raw)
        } catch (_: ClassCastException) {
            preserveInvalid(key)
            fallback
        } catch (_: org.json.JSONException) {
            preserveInvalid(key)
            fallback
        } catch (_: IllegalArgumentException) {
            preserveInvalid(key)
            fallback
        }
    }

    private fun preserveInvalid(key: String) {
        if (!writable()) return
        val raw = prefs.all[key] ?: return
        run {
            synchronized(StudyProgress::class.java) {
                val quarantine = "invalid:$key"
                if (!prefs.contains(quarantine)) {
                    prefs.edit().putString(quarantine, raw.toString()).apply()
                }
            }
        }
    }

    private fun readInt(key: String): Int = try { if (writable()) prefs.getInt(key, 0) else 0 }
        catch (_: ClassCastException) { preserveInvalid(key); 0 }

    private fun readBoolean(key: String): Boolean = try { writable() && prefs.getBoolean(key, false) }
        catch (_: ClassCastException) { preserveInvalid(key); false }

    fun hasRecoveryWarnings(): Boolean = prefs.all.keys.any { it.startsWith("invalid:") }

    private fun lessonKey(id: String, field: String) = "lesson:$id:$field"

    /** Only previously declared completions need full lesson verification for the trail.
     * A declaration alone is not a verified completion under the current publication.
     */
    fun hasDeclaredCompletion(id: String): Boolean =
        readBoolean(lessonKey(id, "completed"))

    fun chapter(lesson: StudyLesson): Int =
        readInt(lessonKey(lesson.id, "chapter")).coerceIn(0, lesson.chapters.lastIndex)

    fun saveChapter(lesson: StudyLesson, index: Int) {
        require(index in lesson.chapters.indices)
        if (writable()) editor().putInt(lessonKey(lesson.id, "chapter"), index).apply()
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
        val reading = readBoolean(lessonKey(lesson.id, "reading"))
        val completed = reading && done == essentials.size &&
            readBoolean(lessonKey(lesson.id, "completed"))
        return LessonStatus(chapter(lesson), done, essentials.size, reading, completed)
    }

    fun markReading(lesson: StudyLesson, value: Boolean): Boolean {
        if (!writable()) return false
        val edit = editor().putBoolean(lessonKey(lesson.id, "reading"), value)
        if (!value) edit.putBoolean(lessonKey(lesson.id, "completed"), false)
        return confirm(edit)
    }

    fun markCompleted(lesson: StudyLesson): Boolean {
        if (!writable()) return false
        val state = status(lesson)
        if (!state.readingDone || state.essentialDone != state.essentialTotal) return false
        return confirm(editor().putBoolean(lessonKey(lesson.id, "completed"), true))
    }

    fun reopen(lesson: StudyLesson): Boolean =
        writable() && confirm(editor().putBoolean(lessonKey(lesson.id, "completed"), false))

    private fun key(lesson: String, exercise: String) = "$lesson:$exercise"

    fun load(lesson: String, exercise: String): Record {
        return read(key(lesson, exercise), Record(), ::decodeRecord)
    }

    private fun decodeRecord(raw: String): Record {
            val json = JSONObject(raw)
            require(json.get("answer") is String && json.get("submitted") is Boolean &&
                json.get("reviewed") is Boolean && json.get("attempts") is Int && json.get("correct") is Int)
            val value = Record(json.getString("answer"), json.getBoolean("submitted"),
                json.getBoolean("reviewed"), json.getInt("attempts"), json.getInt("correct"))
            require(value.answer.length <= 8192 && value.attempts >= 0 && value.correct in 0..value.attempts)
            require(!value.submitted || (value.answer.isNotBlank() && value.attempts > 0))
            require(!value.reviewed || value.answer.isNotBlank())
            return value
    }

    data class QuizAttempt(val answer: String, val correct: Boolean, val timestamp: Long)

    private fun historyKey(lesson: String, exercise: String) = "history:$lesson:$exercise"

    fun history(lesson: String, exercise: String): List<QuizAttempt> {
        return read(historyKey(lesson, exercise), emptyList<QuizAttempt>(), ::decodeHistory)
    }

    private fun decodeHistory(raw: String): List<QuizAttempt> {
            val data = JSONArray(raw)
            require(data.length() <= 50)
            return (0 until data.length()).map { i ->
                val item = data.getJSONObject(i)
                require(item.get("answer") is String && item.get("correct") is Boolean &&
                    (item.get("timestamp") is Long || item.get("timestamp") is Int))
                val event = QuizAttempt(item.getString("answer"), item.getBoolean("correct"), item.getLong("timestamp"))
                require(event.answer.isNotBlank() && event.answer.length <= 128 && event.timestamp > 0)
                event
            }
    }

    /** Record and event share one preferences transaction. Keep the latest 50 events per exercise. */
    fun submitQuiz(lesson: String, exercise: String, answer: String, correct: Boolean): Record {
        if (!writable()) throw java.io.IOException("Unsupported progress schema")
        val previous = load(lesson, exercise)
        if (previous.submitted && previous.answer == answer) {
            if (!confirm(editor().putString(key(lesson, exercise), encode(previous))
                .putString(historyKey(lesson, exercise), encodeHistory(history(lesson, exercise))))) throw java.io.IOException("Progress write failed")
            return previous
        }
        val count = if (previous.attempts == Int.MAX_VALUE) Int.MAX_VALUE else previous.attempts + 1
        val hits = if (correct && previous.correct < count) previous.correct + 1 else previous.correct
        val next = previous.copy(answer = answer, submitted = true, reviewed = false, attempts = count, correct = hits)
        val events = (history(lesson, exercise) + QuizAttempt(answer, correct, System.currentTimeMillis())).takeLast(50)
        if (!confirm(editor().putString(key(lesson, exercise), encode(next))
            .putString(historyKey(lesson, exercise), encodeHistory(events)))) throw java.io.IOException("Progress write failed")
        return next
    }

    private fun encodeHistory(events: List<QuizAttempt>): String {
        val array = JSONArray()
        events.forEach { item ->
            array.put(JSONObject().put("answer", item.answer).put("correct", item.correct).put("timestamp", item.timestamp))
        }
        return array.toString()
    }

    private fun encode(value: Record): String =
        JSONObject().put("answer", value.answer).put("submitted", value.submitted)
            .put("reviewed", value.reviewed).put("attempts", value.attempts).put("correct", value.correct).toString()

    private fun validateBackupEntries(entries: Map<String, Any>) {
        for ((key, value) in entries) {
            when {
                key.startsWith("invalid:") -> Unit // quarantined text is opaque
                key.startsWith("history:") -> decodeHistory(value as String)
                key.startsWith("lesson:") -> Unit // envelope validates type and range
                else -> decodeRecord(value as String)
            }
        }
    }

    /** Call on a worker while study writes are idle. Metadata receipts are not student data. */
    fun exportBackup(): ByteArray {
        check(writable()) { "Unsupported progress schema" }
        val entries = prefs.all.filterKeys { it != "schema_version" && it != "write_receipt" }
            .mapValues { (_, value) -> requireNotNull(value) }
        val bytes = ProgressBackup.encode(entries)
        validateBackupEntries(entries)
        return bytes
    }

    fun isEmptyForRestore(): Boolean = prefs.all.isEmpty()

    /** First import contract: never overwrite or merge an existing store. */
    fun restoreIntoEmpty(bytes: ByteArray): Boolean {
        val entries = ProgressBackup.decode(bytes)
        validateBackupEntries(entries)
        if (prefs.all.isNotEmpty()) return false
        val edit = editor()
        for ((key, value) in entries) {
            when (value) {
                is String -> edit.putString(key, value)
                is Int -> edit.putInt(key, value)
                is Boolean -> edit.putBoolean(key, value)
                else -> error("Unsupported backup value")
            }
        }
        return confirm(edit)
    }

    fun saveReviewed(lesson: String, exercise: String, value: Record): Boolean =
        writable() && confirm(editor().putString(key(lesson, exercise), encode(value)))

    fun save(lesson: String, exercise: String, value: Record) {
        if (writable()) editor().putString(key(lesson, exercise), encode(value)).apply()
    }
}
