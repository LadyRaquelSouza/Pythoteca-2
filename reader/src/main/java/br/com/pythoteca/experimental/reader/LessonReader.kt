package br.com.pythoteca.experimental.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery
import br.com.pythoteca.experimental.reader.catalog.StudyLesson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private sealed interface ReadingState {
    data object Loading : ReadingState
    data object Unavailable : ReadingState
    data object Failed : ReadingState
    data class Ready(val lesson: StudyLesson) : ReadingState
}

/** No arbitrary URLs or unsigned fixture fallback. Work leaves the main thread. */
@Composable
internal fun LessonReader(publication: CatalogDiscovery.Publication?, lessonId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { StudyProgress(context) }
    var state by remember(publication, lessonId) { mutableStateOf<ReadingState>(ReadingState.Loading) }
    var retry by remember(publication, lessonId) { mutableIntStateOf(0) }
    var chapter by remember(publication, lessonId) { mutableIntStateOf(0) }
    var showProgress by remember(publication, lessonId) { mutableStateOf(false) }
    var exercises by remember(publication, lessonId) { mutableStateOf(false) }
    LaunchedEffect(publication, lessonId, retry) {
        state = ReadingState.Loading
        state = if (publication == null) ReadingState.Unavailable else try {
            val lesson = withContext(Dispatchers.IO) { publication.studyLesson(lessonId) }
            chapter = store.chapter(lesson)
            ReadingState.Ready(lesson)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: java.io.IOException) {
            ReadingState.Failed
        } catch (_: IllegalArgumentException) {
            ReadingState.Failed
        }
    }
    val ready = state as? ReadingState.Ready
    if (exercises && ready != null) {
        androidx.activity.compose.BackHandler { exercises = false }
        LessonExercises(ready.lesson) { exercises = false }
        return
    }
    if (showProgress && ready != null) {
        val lesson = ready.lesson
        var progress by remember(lesson) { mutableStateOf(store.status(lesson)) }
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        var writeError by remember { mutableStateOf(false) }
        androidx.activity.compose.BackHandler { if (!busy && !writeError) showProgress = false }
        fun persist(action: () -> Boolean) {
            if (busy) return
            busy = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { action() }
                    writeError = !result
                    if (result) progress = store.status(lesson)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { writeError = true }
                finally { busy = false }
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy && !writeError, onClick = { showProgress = false }) { Text("Voltar aos capítulos") }
            Text("Progresso da aula", style = MaterialTheme.typography.headlineSmall)
            Text("Essenciais concluídos: ${progress.essentialDone} de ${progress.essentialTotal}")
            Text("Exercícios opcionais não impedem a conclusão.")
            if (writeError) Text("Falha ao gravar. Repita a confirmação.", color = MaterialTheme.colorScheme.error)
            Row {
                Checkbox(enabled = !busy, checked = progress.readingDone, onCheckedChange = { value ->
                    persist { store.markReading(lesson, value) }
                })
                Text("Declaro que concluí a leitura", modifier = Modifier.padding(top = 12.dp))
            }
            if (progress.completed) {
                Text("Aula concluída")
                OutlinedButton(enabled = !busy, onClick = { persist { store.reopen(lesson) } }) { Text("Reabrir aula") }
            } else {
                Button(enabled = !busy && progress.readingDone && progress.essentialDone == progress.essentialTotal,
                    onClick = { persist { store.markCompleted(lesson) } }) { Text("Concluir aula") }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("Voltar às aulas") }
        when (val current = state) {
            ReadingState.Loading -> { CircularProgressIndicator(); Text("Carregando aula verificada") }
            ReadingState.Unavailable -> Text("Nenhuma publicação autenticada disponível.")
            ReadingState.Failed -> {
                Text("Não foi possível carregar uma aula válida.")
                OutlinedButton(onClick = { retry++ }) { Text("Tentar novamente") }
            }
            is ReadingState.Ready -> {
                val lesson = current.lesson
                val item = lesson.chapters[chapter]
                Text(lesson.title, style = MaterialTheme.typography.headlineSmall)
                Text("Capítulo ${chapter + 1} de ${lesson.chapters.size}")
                key(chapter) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (chapter == 0) {
                            Text("Objetivos", style = MaterialTheme.typography.titleMedium)
                            Text(lesson.objectives)
                        }
                        Text(item.title, style = MaterialTheme.typography.titleLarge)
                        Text(item.text)
                        if (item.example.isNotBlank()) {
                            Text("Exemplo", style = MaterialTheme.typography.titleMedium)
                            Text(item.example)
                        }
                        if (chapter == lesson.chapters.lastIndex && lesson.source.isNotBlank()) {
                            Text("Referências e contexto", style = MaterialTheme.typography.titleMedium)
                            Text(lesson.source)
                        }
                    }
                }
                TextButton(onClick = { showProgress = true }) { Text("Progresso da aula") }
                if (lesson.exercises.isNotEmpty()) {
                    OutlinedButton(onClick = { exercises = true }, modifier = Modifier.fillMaxWidth()) { Text("Abrir exercícios") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { chapter--; store.saveChapter(lesson, chapter) }, enabled = chapter > 0, modifier = Modifier.weight(1f)) { Text("Anterior") }
                    Button(onClick = { chapter++; store.saveChapter(lesson, chapter) }, enabled = chapter < lesson.chapters.lastIndex, modifier = Modifier.weight(1f)) { Text("Próximo") }
                }
            }
        }
    }
}
