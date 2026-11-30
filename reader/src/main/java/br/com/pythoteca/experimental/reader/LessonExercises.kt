package br.com.pythoteca.experimental.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    val items = if (includeOptional) lesson.exercises else lesson.exercises.filter { it.required }
    var index by remember(lesson, includeOptional) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Voltar aos capítulos") }
        Text("Exercícios", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !includeOptional, onClick = { includeOptional = false }, label = { Text("Essenciais") })
            FilterChip(selected = includeOptional, onClick = { includeOptional = true }, label = { Text("Todos") })
        }
        Text("Progresso salvo neste aparelho", style = MaterialTheme.typography.labelSmall)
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
                                onClick = { attempt.answer = option.id; attempt.submitted = false; attempt.solution = false; save() },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text((if (attempt.answer == option.id) "● " else "○ ") + option.text) }
                        }
                        if (attempt.submitted && attempt.answer == exercise.answer && exercise.explanation.isNotBlank()) Text(exercise.explanation)
                    } else {
                        OutlinedTextField(value = attempt.answer, onValueChange = {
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
                            OutlinedButton(enabled = attempt.answer.isNotBlank(), onClick = { attempt.reviewed = true; save() }) { Text("Marcar como revisado") }
                        }
                    }
                    if (attempt.reviewed) Text("Resposta revisada")
                }
            }
            if (exercise.mode == StudyLesson.Mode.QUIZ) {
                if (attempt.submitted) Text(if (attempt.answer == exercise.answer) "Resposta correta" else "Resposta incorreta. Você pode tentar novamente.")
                Button(enabled = attempt.answer.isNotEmpty() && !attempt.submitted, onClick = {
                    val next = store.submitQuiz(lesson.id, exercise.id, attempt.answer, attempt.answer == exercise.answer)
                    attempt.submitted = next.submitted
                    attempt.count = next.attempts
                    attempt.correct = next.correct
                }, modifier = Modifier.fillMaxWidth()) { Text("Conferir resposta") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { index-- }, enabled = index > 0, modifier = Modifier.weight(1f)) { Text("Anterior") }
                Button(onClick = { index++ }, enabled = index < items.lastIndex, modifier = Modifier.weight(1f)) { Text("Próximo") }
            }
        }
    }
}
