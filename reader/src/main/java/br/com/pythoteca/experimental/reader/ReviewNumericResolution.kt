package br.com.pythoteca.experimental.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Experimental panel. Parent owns scrolling and navigation; do not remove
 * this panel while it has unsaved edits or an operation in flight.
 */
@Composable
internal fun ReviewNumericResolution(worker: ReviewNumericWorker, onClose: () -> Unit) {
    val state by worker.state.collectAsState()
    val exercise = state.view?.exercise
    val ready = !state.busy && !state.error && state.view?.requiresReload == false
    LaunchedEffect(worker) {
        val current = worker.state.value
        if (!current.busy && current.view == null) worker.reload(current)
    }
    Text("Revisão matemática", style = MaterialTheme.typography.headlineSmall)
    if (exercise == null) {
        BackHandler(enabled = state.busy) {}
        if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (state.error || state.view == null || state.view?.requiresReload == true) {
            Text("Estado não confirmado. Recarregue antes de continuar.")
            Button(enabled = !state.busy,onClick = { worker.reload(state) }) { Text("Recarregar") }
        } else Text("Nenhum exercício ativo.")
        OutlinedButton(enabled = !state.busy,onClick = onClose) { Text("Voltar") }
        return
    }
    key(exercise.sessionId,exercise.attemptNumber) {
        var answer by rememberSaveable { mutableStateOf(exercise.answer) }
        var notes by rememberSaveable { mutableStateOf(exercise.notes) }
        var baseAnswer by rememberSaveable { mutableStateOf(exercise.answer) }
        var baseNotes by rememberSaveable { mutableStateOf(exercise.notes) }
        var pending by rememberSaveable { mutableStateOf("") }
        var confirmFinish by rememberSaveable { mutableStateOf(false) }
        var conflict by rememberSaveable { mutableStateOf(false) }
        var rejected by rememberSaveable { mutableStateOf(false) }

        // Acknowledgement follows the persisted field, not merely enqueue success.
        LaunchedEffect(state.generation,state.busy) {
            if (!state.busy && ready) {
                if (pending.isNotEmpty()) {
                    if (pending == "answer" && exercise.answer == answer) baseAnswer = answer
                    else if (pending == "notes" && exercise.notes == notes) baseNotes = notes
                    else rejected = true
                    pending = ""
                }
                if (exercise.answer != baseAnswer) {
                    if (answer == baseAnswer || answer == exercise.answer) {
                        answer = exercise.answer
                        baseAnswer = exercise.answer
                    } else conflict = true
                }
                if (exercise.notes != baseNotes) {
                    if (notes == baseNotes || notes == exercise.notes) {
                        notes = exercise.notes
                        baseNotes = exercise.notes
                    } else conflict = true
                }
            }
        }
        val dirty = answer != exercise.answer || notes != exercise.notes
        val blocked = state.busy || pending.isNotEmpty() || dirty || conflict
        val editable = ready && pending.isEmpty() && !conflict && !exercise.finished &&
            exercise.status == ReviewNumericAttempt.Status.EDITING
        fun dispatch(action: ReviewNumericCoordinator.Action) {
            rejected = !worker.apply(state,action)
        }
        BackHandler(enabled = true) { if (!blocked) onClose() }
        Text("Converta ${exercise.source} (base ${exercise.sourceBase}) para a base ${exercise.targetBase}.",
            style = MaterialTheme.typography.titleLarge)
        Text("Tentativa ${exercise.attemptNumber}")
        OutlinedTextField(value = notes,onValueChange = {
            if (it.length <= ReviewNumericAttempt.MAX_NOTES) notes = it
        },enabled = editable,label = { Text("Bloco de rascunhos") },
            minLines = 5,maxLines = 12,modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = answer,onValueChange = {
            if (it.length <= ReviewNumericAttempt.MAX_ANSWER) answer = it
        },enabled = editable,label = { Text("Sua resposta") },
            singleLine = true,modifier = Modifier.fillMaxWidth())
        if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (state.error || state.view?.requiresReload == true) {
            Text("Não foi possível confirmar o estado gravado. Suas edições locais permanecem nesta tela.")
            Button(enabled = !state.busy,onClick = { worker.reload(state) }) { Text("Recarregar") }
        } else if (conflict || (dirty && !editable && !state.busy && pending.isEmpty())) {
            Text("O estado gravado mudou. Confira seus rascunhos antes de descartá-los.")
            OutlinedButton(onClick = {
                answer = exercise.answer; notes = exercise.notes
                baseAnswer = exercise.answer; baseNotes = exercise.notes
                pending = ""; conflict = false; rejected = false
            }) { Text("Usar versão gravada e descartar edições locais") }
        } else if (dirty || pending.isNotEmpty()) {
            Text("Edições ainda não confirmadas no armazenamento.")
        } else if (ready) Text("Rascunho gravado")
        if (rejected) Text("Operação não confirmada. Confira o estado e tente novamente.")
        if (state.outcome == ReviewNumericCoordinator.Outcome.INVALID)
            Text("Resposta inválida para esta base. Corrija a entrada.")
        if (state.outcome == ReviewNumericCoordinator.Outcome.FULL)
            Text("Histórico cheio. A resolução permanece preservada.")
        Button(enabled = editable && dirty,onClick = {
            val field = if (notes != exercise.notes) "notes" else "answer"
            val action = if (field == "notes") ReviewNumericCoordinator.Action.Notes(notes)
                else ReviewNumericCoordinator.Action.Answer(answer)
            pending = field
            if (!worker.apply(state,action)) { pending = ""; rejected = true }
        }) { Text("Salvar rascunho") }
        if (editable && dirty && notes != exercise.notes && answer != exercise.answer)
            Text("Salve novamente se ainda houver alterações na resposta.")
        when (exercise.status) {
            ReviewNumericAttempt.Status.EDITING -> Button(enabled = editable && !blocked && answer.isNotBlank(),
                onClick = { dispatch(ReviewNumericCoordinator.Action.Submit) }) { Text("Conferir resposta") }
            ReviewNumericAttempt.Status.INCORRECT -> {
                Text("Resposta incorreta. A referência permanece bloqueada.")
                OutlinedButton(enabled = ready && !blocked && exercise.canRetry,
                    onClick = { dispatch(ReviewNumericCoordinator.Action.Retry) }) { Text("Tentar novamente") }
            }
            ReviewNumericAttempt.Status.CORRECT -> {
                Text("Resposta correta")
                if (ready) exercise.reference?.let { Text("Referência: $it") }
            }
        }
        if (exercise.finished) {
            Button(enabled = ready && !blocked,onClick = {
                dispatch(ReviewNumericCoordinator.Action.Archive)
            }) { Text("Arquivar resolução") }
        } else {
            OutlinedButton(enabled = ready && !blocked,onClick = { confirmFinish = true }) {
                Text("Encerrar resolução")
            }
        }
        OutlinedButton(enabled = !blocked,onClick = onClose) { Text("Voltar") }
        if (confirmFinish) AlertDialog(onDismissRequest = { confirmFinish = false },
            title = { Text("Encerrar resolução?") },
            text = { Text("A resolução será congelada. Se não houver acerto confirmado, o gabarito continuará bloqueado.") },
            confirmButton = { TextButton(enabled = ready && !blocked,onClick = {
                confirmFinish = false
                dispatch(ReviewNumericCoordinator.Action.Finish)
            }) { Text("Confirmar encerramento") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Continuar estudando") } })
    }
}
