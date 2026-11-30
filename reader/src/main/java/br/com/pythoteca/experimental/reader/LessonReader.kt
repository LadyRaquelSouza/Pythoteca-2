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
        androidx.activity.compose.BackHandler { showProgress = false }
        val lesson = ready.lesson
        var progress by remember(lesson) { mutableStateOf(store.status(lesson)) }
        fun refresh() { progress = store.status(lesson) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { showProgress = false }) { Text("Voltar aos capítulos") }
            Text("Progresso da aula", style = MaterialTheme.typography.headlineSmall)
            Text("Essenciais concluídos: ${progress.essentialDone} de ${progress.essentialTotal}")
            Text("Exercícios opcionais não impedem a conclusão.")
            Row {
                Checkbox(checked = progress.readingDone, onCheckedChange = {
                    store.markReading(lesson, it); refresh()
                })
                Text("Declaro que concluí a leitura", modifier = Modifier.padding(top = 12.dp))
            }
            if (progress.completed) {
                Text("Aula concluída")
                OutlinedButton(onClick = { store.reopen(lesson); refresh() }) { Text("Reabrir aula") }
            } else {
                Button(enabled = progress.readingDone && progress.essentialDone == progress.essentialTotal,
                    onClick = { store.markCompleted(lesson); refresh() }) { Text("Concluir aula") }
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
