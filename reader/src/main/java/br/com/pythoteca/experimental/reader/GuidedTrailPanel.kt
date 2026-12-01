package br.com.pythoteca.experimental.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun GuidedTrailPanel(
    publication: CatalogDiscovery.Publication?,
    store: StudyProgress,
    catalogStatus: String,
    catalogBusy: Boolean,
    onRefreshCatalog: () -> Unit,
    onOpen: (String) -> Unit
) {
    Text("Trilha de estudos", style = MaterialTheme.typography.headlineSmall)
    Text(catalogStatus)
    OutlinedButton(enabled = !catalogBusy, onClick = onRefreshCatalog) { Text("Atualizar catálogo") }
    if (publication == null) {
        Text("Nenhum catálogo autenticado disponível.")
        return
    }
    if (store.schema() == StudyProgress.Schema.UNSUPPORTED) {
        Text("Versão dos dados de estudo incompatível. Nenhum dado será alterado.", color = MaterialTheme.colorScheme.error)
        return
    }
    val metadata = remember(publication) { publication.catalog.lessons.associateBy { it.id } }
    var retry by remember(publication) { mutableIntStateOf(0) }
    var plan by remember(publication, retry) { mutableStateOf<GuidedTrail.Plan?>(null) }
    var expanded by remember(publication) { mutableStateOf<Int?>(null) }
    LaunchedEffect(publication, retry) {
        plan = withContext(Dispatchers.IO) {
            val completion = mutableMapOf<String, Boolean>()
            for (id in GuidedTrail.orderedIds) {
                if (id !in metadata) continue
                if (!store.hasDeclaredCompletion(id)) {
                    completion[id] = false
                    continue
                }
                try {
                    completion[id] = store.status(publication.studyLesson(id)).completed
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: java.io.IOException) {
                    // Unknown is neither complete nor pending.
                } catch (_: IllegalArgumentException) {
                    // Invalid content cannot establish completion.
                }
            }
            GuidedTrail.plan(metadata.keys, completion)
        }
    }
    val current = plan
    if (current == null) {
        CircularProgressIndicator()
        Text("Conferindo progresso da trilha")
        return
    }
    Text("${current.completed} de ${current.entries.size} aulas concluídas")
    LinearProgressIndicator(progress = { current.completed.toFloat() / current.entries.size },
        modifier = Modifier.fillMaxWidth())
    val next = current.next
    if (next == null) {
        Text("Percurso concluído")
    } else {
        Text("Próxima aula recomendada", style = MaterialTheme.typography.titleMedium)
        Text(metadata[next.id]?.title ?: next.id)
        when (next.state) {
            GuidedTrail.State.PENDING -> Button(onClick = { onOpen(next.id) }) { Text("Continuar trilha") }
            GuidedTrail.State.UNKNOWN -> {
                Text("Não foi possível confirmar a conclusão desta aula.")
                OutlinedButton(onClick = { retry++ }) { Text("Verificar novamente") }
                OutlinedButton(onClick = { onOpen(next.id) }) { Text("Abrir aula") }
            }
            GuidedTrail.State.UNAVAILABLE -> Text("Aula ausente da publicação autenticada. Não será ignorada automaticamente.")
            GuidedTrail.State.COMPLETE -> Unit
        }
    }
    Text("A ordem é recomendada. Você pode consultar outras aulas sem perder seu progresso.")
    val states = current.entries.associateBy { it.id }
    GuidedTrail.stages.forEachIndexed { index, stage ->
        val count = stage.ids.count { states[it]?.state == GuidedTrail.State.COMPLETE }
        OutlinedButton(onClick = { expanded = if (expanded == index) null else index },
            modifier = Modifier.fillMaxWidth()) {
            Text("Etapa ${index + 1} · ${stage.title} ($count/${stage.ids.size})")
        }
        if (expanded == index) stage.ids.forEach { id ->
            val entry = states.getValue(id)
            val label = when (entry.state) {
                GuidedTrail.State.COMPLETE -> "Concluída"
                GuidedTrail.State.PENDING -> "Pendente"
                GuidedTrail.State.UNKNOWN -> "Não verificada"
                GuidedTrail.State.UNAVAILABLE -> "Indisponível"
            }
            Text("$label · ${metadata[id]?.title ?: id}")
            if (id in metadata) TextButton(onClick = { onOpen(id) }) { Text("Abrir ${metadata.getValue(id).title}") }
        }
    }
    Text("Revisões intercaladas serão integradas em uma próxima etapa.")
}
