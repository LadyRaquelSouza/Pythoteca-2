package br.com.pythoteca.experimental.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import br.com.pythoteca.experimental.reader.catalog.StudyLesson

private class Attempt(initial: StudyProgress.Record) {
    var answer by mutableStateOf(initial.answer)
    var submitted by mutableStateOf(initial.submitted)
    var count by mutableIntStateOf(initial.attempts)
    var correct by mutableIntStateOf(initial.correct)
    var hint by mutableStateOf(false)
    var solution by mutableStateOf(false)
    var reviewed by mutableStateOf(initial.reviewed)
    fun record() = StudyProgress.Record(answer, submitted, reviewed, count, correct)
}

@Composable
internal fun LessonExercises(lesson: StudyLesson, onBack: () -> Unit) {
    var includeOptional by remember(lesson) { mutableStateOf(false) }
    val context = LocalContext.current
    val store = remember(context) { StudyProgress(context) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var writeError by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(busy || writeError) { }
    val items = if (includeOptional) lesson.exercises else lesson.exercises.filter { it.required }
    var index by remember(lesson, includeOptional) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = !busy && !writeError, onClick = onBack) { Text("Voltar aos capítulos") }
        Text("Exercícios", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(enabled = !busy && !writeError, selected = !includeOptional, onClick = { includeOptional = false }, label = { Text("Essenciais") })
            FilterChip(selected = includeOptional, onClick = { includeOptional = true }, label = { Text("Todos") })
        }
        if (writeError) Text("Falha ao gravar. Repita a confirmação.", color = MaterialTheme.colorScheme.error)
        Text("Progresso local neste aparelho", style = MaterialTheme.typography.labelSmall)
        if (items.isEmpty()) {
            Text("Nenhum exercício neste grupo.")
        } else {
            val exercise = items[index]
            val attempt = remember(lesson.id, exercise.id) {
                val saved = store.load(lesson.id, exercise.id)
                Attempt(if (exercise.mode == StudyLesson.Mode.QUIZ && exercise.options.none { it.id == saved.answer })
                    saved.copy(answer = "", submitted = false, reviewed = false) else saved)
            }
            fun save() = store.save(lesson.id, exercise.id, attempt.record())
            Text("Exercício ${index + 1} de ${items.size}")
            key(exercise.id) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(exercise.title, style = MaterialTheme.typography.titleMedium)
                    Text(if (exercise.required) "Essencial" else "Opcional")
                    Text(exercise.prompt)
                    if (exercise.mode == StudyLesson.Mode.QUIZ) {
                        Text("Tentativas: ${attempt.count} · Acertos: ${attempt.correct}")
                        exercise.options.forEach { option ->
                            OutlinedButton(
                                enabled = !busy && !writeError,
                                onClick = { attempt.answer = option.id; attempt.submitted = false; attempt.solution = false; save() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text((if (attempt.answer == option.id) "● " else "○ ") + option.text) }
                        }
                        if (attempt.submitted && attempt.answer == exercise.answer && exercise.explanation.isNotBlank()) Text(exercise.explanation)
                    } else {
                        OutlinedTextField(enabled = !busy && !writeError, value = attempt.answer, onValueChange = {
                            attempt.answer = it.take(8192); attempt.reviewed = false; save()
                        }, label = { Text("Sua resposta") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                        Text("Resposta livre: compare sua resposta com a solução. Não há correção automática.")
                    }
                    if (exercise.hint.isNotBlank()) {
                        TextButton(onClick = { attempt.hint = !attempt.hint }) { Text(if (attempt.hint) "Ocultar pista" else "Ver pista") }
                        if (attempt.hint) Text(exercise.hint)
                    }
                    TextButton(onClick = { attempt.solution = !attempt.solution }) { Text(if (attempt.solution) "Ocultar solução" else "Ver solução") }
                    if (attempt.solution) {
                        if (exercise.mode == StudyLesson.Mode.QUIZ) {
                            Text("Alternativa correta: " + exercise.options.first { it.id == exercise.answer }.text)
                        }
                        if (exercise.solution.isNotBlank()) Text(exercise.solution)
                        if (exercise.explanation.isNotBlank()) Text(exercise.explanation)
                        if (exercise.mode == StudyLesson.Mode.TEXT) {
                            OutlinedButton(enabled = !busy && attempt.answer.isNotBlank(), onClick = {
                                if (!busy) {
                                    val record = attempt.record().copy(reviewed = true)
                                    busy = true
                                    scope.launch {
                                        try {
                                            writeError = !withContext(Dispatchers.IO) { store.saveReviewed(lesson.id, exercise.id, record) }
                                            if (!writeError) attempt.reviewed = true
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { writeError = true }
                                        finally { busy = false }
                                    }
                                }
                            }) { Text("Marcar como revisado") }
                        }
                    }
                    if (attempt.reviewed) Text("Resposta revisada")
                }
            }
            if (exercise.mode == StudyLesson.Mode.QUIZ) {
                if (attempt.submitted) Text(if (attempt.answer == exercise.answer) "Resposta correta" else "Resposta incorreta. Você pode tentar novamente.")
                Button(enabled = !busy && attempt.answer.isNotEmpty() && !attempt.submitted, onClick = {
                    if (!busy) {
                        val answer = attempt.answer
                        busy = true
                        scope.launch {
                            try {
                                val next = withContext(Dispatchers.IO) { store.submitQuiz(lesson.id, exercise.id, answer, answer == exercise.answer) }
                                attempt.submitted = next.submitted
                                attempt.count = next.attempts
                                attempt.correct = next.correct
                                writeError = false
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { writeError = true }
                            finally { busy = false }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Conferir resposta") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { index-- }, enabled = !busy && !writeError && index > 0, modifier = Modifier.weight(1f)) { Text("Anterior") }
                Button(onClick = { index++ }, enabled = !busy && !writeError && index < items.lastIndex, modifier = Modifier.weight(1f)) { Text("Próximo") }
            }
        }
    }
}
