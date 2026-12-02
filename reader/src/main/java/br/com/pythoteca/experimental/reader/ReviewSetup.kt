package br.com.pythoteca.experimental.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Configuration only. No unsigned bank, fake session or executable capability. */
@Composable
internal fun ReviewSetup(
    disciplines: Map<String,String>,
    availableFormats: Set<ReviewSession.Format>,
    bankReady: Boolean,
    onStart: (ReviewSession.Request) -> Unit
) {
    var purpose by rememberSaveable { mutableStateOf(ReviewSession.Purpose.RECOVERY.name) }
    var discipline by rememberSaveable { mutableStateOf("") }
    var format by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable { mutableIntStateOf(6) }
    var disciplineMenu by remember { mutableStateOf(false) }
    var formatMenu by remember { mutableStateOf(false) }
    val labels = mapOf(
        ReviewSession.Format.SINGLE_CHOICE to "Escolha única",
        ReviewSession.Format.MULTIPLE_CHOICE to "Seleção múltipla",
        ReviewSession.Format.TRUE_FALSE to "Verdadeiro ou falso",
        ReviewSession.Format.TEXT to "Discursiva",
        ReviewSession.Format.CODE to "Construção de código"
    )
    val chosen = if (format.isEmpty()) availableFormats else availableFormats.filter { it.name == format }.toSet()
    val validDiscipline = discipline.isEmpty() || discipline in disciplines
    Text("Revisão", style = MaterialTheme.typography.headlineSmall)
    Text("Configure uma sessão independente da trilha. Revisar não é obrigatório para avançar.")
    Text("Objetivo da sessão", style = MaterialTheme.typography.titleMedium)
    ReviewSession.Purpose.entries.forEach { item ->
        val label = if (item == ReviewSession.Purpose.RECOVERY) "Recuperar conhecimentos" else "Diagnóstico"
        OutlinedButton(onClick = { purpose = item.name }, modifier = Modifier.fillMaxWidth()) {
            Text((if (purpose == item.name) "● " else "○ ") + label)
        }
    }
    Text(if (purpose == ReviewSession.Purpose.RECOVERY.name)
        "Somente conhecimentos estudados ou reconhecidos como conhecidos."
        else "Pode incluir conhecimentos ainda não estudados. Não mede esquecimento.")
    Text("Disciplina", style = MaterialTheme.typography.titleMedium)
    Box {
        OutlinedButton(onClick = { disciplineMenu = true }) { Text(if (discipline.isEmpty()) "Todas as disciplinas" else disciplines[discipline] ?: "Disciplina indisponível") }
        DropdownMenu(expanded = disciplineMenu, onDismissRequest = { disciplineMenu = false }) {
            DropdownMenuItem(text = { Text("Todas as disciplinas") }, onClick = { discipline = ""; disciplineMenu = false })
            disciplines.forEach { (id,label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { discipline = id; disciplineMenu = false })
            }
        }
    }
    Text("Modalidade", style = MaterialTheme.typography.titleMedium)
    Box {
        OutlinedButton(onClick = { formatMenu = true }) { Text(if (format.isEmpty()) "Formatos variados" else labels[ReviewSession.Format.valueOf(format)] ?: format) }
        DropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
            DropdownMenuItem(text = { Text("Formatos variados") }, onClick = { format = ""; formatMenu = false })
            labels.forEach { (kind,label) ->
                DropdownMenuItem(text = { Text(if (kind in availableFormats) label else "$label (indisponível)") },
                    enabled = kind in availableFormats,
                    onClick = { format = kind.name; formatMenu = false })
            }
        }
    }
    Text("Quantidade máxima: $limit atividades")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = limit > 1, onClick = { limit-- }) { Text("Diminuir") }
        OutlinedButton(enabled = limit < 50, onClick = { limit++ }) { Text("Aumentar") }
    }
    if (!bankReady) Text("Banco de revisão autenticado ainda indisponível.")
    else if (chosen.isEmpty() || !validDiscipline) Text("Nenhuma atividade disponível para esta configuração.")
    val canStart = bankReady && chosen.isNotEmpty() && validDiscipline
    Button(enabled = canStart,
        onClick = {
            if (canStart) onStart(ReviewSession.Request(ReviewSession.Purpose.valueOf(purpose),
                discipline.ifEmpty { null }, chosen, limit))
        }, modifier = Modifier.fillMaxWidth()) {
        Text("Iniciar revisão")
    }
}
