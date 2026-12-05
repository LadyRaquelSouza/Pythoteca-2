package br.com.pythoteca.experimental.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Caller owns the session and its lifecycle. No production bank is connected here. */
@Composable
internal fun ReviewResolution(controller: ReviewController, onClose: () -> Unit) {
    var revision by remember(controller) { mutableIntStateOf(0) }
    var confirmFinish by remember(controller) { mutableStateOf(false) }
    // Controller is UI-thread confined, not observable; publish a revision after each mutation.
    val view = remember(controller, revision) {
        Triple(controller.question(), controller.response(), controller.summary())
    }
    val (question, response, summary) = view
    val finished = controller.finished
    val position = controller.position
    Text(if (controller.purpose == ReviewSession.Purpose.DIAGNOSTIC) "Sessão diagnóstica" else "Sessão de revisão",
        style = MaterialTheme.typography.headlineSmall)
    if (finished) {
        Text("Resumo da sessão", style = MaterialTheme.typography.titleLarge)
        Text("Atividades propostas: ${summary.total}")
        Text("Acertos objetivos: ${summary.correct}")
        Text("Erros objetivos: ${summary.incorrect}")
        Text("Discursivas autoavaliadas: ${summary.selfReviewed}")
        Text("Não respondidas: ${summary.unanswered}")
        Text("Com assistência: ${summary.assisted}")
        Text("Assistência pode coincidir com outras categorias. Autoavaliação não equivale a acerto.")
        Button(onClick = onClose) { Text("Encerrar resumo") }
        return
    }
    Text("Atividade ${position + 1} de ${controller.size}")
    LinearProgressIndicator(progress = { (summary.total-summary.unanswered).toFloat()/summary.total },
        modifier = Modifier.fillMaxWidth())
    Text(question.title, style = MaterialTheme.typography.titleMedium)
    Text(question.prompt)
    val editable = response.result == ReviewController.Result.UNANSWERED
    if (question.format == "quiz") {
        question.options.forEach { option ->
            OutlinedButton(enabled = editable, onClick = {
                if (controller.draft(option.id())) revision++
            }, modifier = Modifier.fillMaxWidth()) {
                Text((if (response.draft == option.id()) "● " else "○ ") + option.text())
            }
        }
        Button(enabled = editable && response.draft.isNotBlank(),
            onClick = { if (controller.submit()) revision++ }) { Text("Conferir resposta") }
    } else {
        OutlinedTextField(value = response.draft, onValueChange = {
            if (controller.draft(it)) revision++
        }, enabled = editable, label = { Text("Sua resposta") },
            minLines = 3, modifier = Modifier.fillMaxWidth())
        if (editable) Text("Resposta em rascunho. Avaliação discursiva ainda indisponível.")
    }
    when (response.result) {
        ReviewController.Result.CORRECT -> Text("Resposta correta")
        ReviewController.Result.INCORRECT -> {
            Text("Resposta incorreta. A referência permanece bloqueada.")
            OutlinedButton(enabled = response.priorErrors.size < ReviewController.MAX_PRIOR_ERRORS,
                onClick = { if (controller.retry()) revision++ }) { Text("Tentar novamente") }
        }
        ReviewController.Result.SELF_REVIEWED -> Text("Autoavaliação registrada")
        ReviewController.Result.UNANSWERED -> Unit
    }
    controller.feedback()?.let { Text(it) }
    if (question.hintCount > 0) {
        OutlinedButton(enabled = response.hintsShown < question.hintCount, onClick = {
            if (controller.nextHint() != null) revision++
        }) { Text("Mostrar próxima pista") }
        controller.revealedHints().forEachIndexed { index, hint -> Text("Pista ${index + 1}: $hint") }
    }
    if (controller.canConsult() && !response.solutionSeen) {
        OutlinedButton(onClick = { if (controller.revealSolution() != null) revision++ }) {
            Text("Consultar referência")
        }
    } else if (controller.canConsult()) controller.revealedSolution()?.let {
        Text("Resposta de referência", style = MaterialTheme.typography.titleMedium)
        Text(it)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = position > 0, onClick = {
            if (controller.move(position - 1)) revision++
        }) { Text("Anterior") }
        OutlinedButton(enabled = position + 1 < controller.size, onClick = {
            if (controller.move(position + 1)) revision++
        }) { Text("Próxima") }
    }
    OutlinedButton(onClick = { confirmFinish = true }) { Text("Finalizar sessão") }
    if (confirmFinish) AlertDialog(onDismissRequest = { confirmFinish = false },
        title = { Text("Finalizar revisão?") },
        text = { Text("Atividades sem confirmação: ${summary.unanswered}. Após finalizar, as respostas não poderão ser alteradas nesta sessão.") },
        confirmButton = { TextButton(onClick = {
            confirmFinish = false
            controller.finish()
            revision++
        }) { Text("Confirmar encerramento") } },
        dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Continuar revisando") } })
}
