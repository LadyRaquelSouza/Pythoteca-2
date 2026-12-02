package br.com.pythoteca.experimental.reader

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Night = darkColorScheme(
    primary = Color(0xFF83E2AC), onPrimary = Color(0xFF10251A),
    background = Color(0xFF101816), onBackground = Color(0xFFF1F6F3),
    surface = Color(0xFF1B2925), onSurface = Color(0xFFF1F6F3),
    surfaceVariant = Color(0xFF263832), onSurfaceVariant = Color(0xFFD1DED7),
    outline = Color(0xFF8DA69A)
)
private val Day = lightColorScheme(
    primary = Color(0xFF14663F), onPrimary = Color.White,
    background = Color(0xFFF3F7F4), onBackground = Color(0xFF14251D),
    surface = Color.White, onSurface = Color(0xFF14251D),
    surfaceVariant = Color(0xFFE1ECE5), onSurfaceVariant = Color(0xFF31483B),
    outline = Color(0xFF627B6C)
)
private enum class Destination(val label: String) {
    HOME("Início"), TRAIL("Trilha de estudos"), LIBRARY("Biblioteca"),
    MULTI("Multidisciplinas"), REVIEW("Revisão"), LAB("Laboratórios"), DATA("Dados e preferências")
}
private val disciplines = listOf(
    "Arquitetura de Computadores", "Lógica de Programação", "Java",
    "Sistemas Operacionais", "Tecnologia da Informação", "Modelagem de Dados", "Python"
)

@Composable
internal fun StudyShell(status: String, onPing: () -> Unit, onPython: () -> Unit, publication: br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery.Publication? = null,
    catalogStatus: String = "", catalogBusy: Boolean = false, onRefreshCatalog: () -> Unit = {}) {
    val context = LocalContext.current
    val progressStore = remember(context) { StudyProgress(context) }
    var screen by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    var dark by rememberSaveable { mutableStateOf(true) }
    var discipline by rememberSaveable { mutableStateOf("") }
    var lessonId by remember(publication) { mutableStateOf("") }
    val destination = Destination.valueOf(screen)
    val scope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    var backupMessage by rememberSaveable { mutableStateOf("") }
    var confirmBackup by rememberSaveable { mutableStateOf("") }
    var pickerPending by rememberSaveable { mutableStateOf(false) }
    var restoreAvailable by remember { mutableStateOf(progressStore.isEmptyForRestore()) }
    fun backupOperation(operation: suspend () -> String) {
        backupBusy = true
        scope.launch {
            try {
                backupMessage = withContext(Dispatchers.IO) { operation() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                backupMessage = "Não foi possível concluir a operação. Confira o arquivo e o armazenamento. Uma exportação interrompida pode deixar um arquivo incompleto."
            } finally {
                restoreAvailable = progressStore.isEmptyForRestore()
                backupBusy = false
            }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        pickerPending = false
        if (uri != null) backupOperation {
            val bytes = progressStore.exportBackup()
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException()
            stream.use { it.write(bytes); it.flush() }
            "Backup exportado. Guarde o arquivo em local seguro."
        } else backupMessage = "Exportação cancelada."
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pickerPending = false
        if (uri != null) backupOperation {
            if (!progressStore.isEmptyForRestore()) "Importação bloqueada: existem dados locais."
            else {
                val stream = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException()
                val bytes = stream.use { ProgressBackup.readBounded(it) }
                if (progressStore.restoreIntoEmpty(bytes)) "Progresso restaurado."
                else "Restauração não confirmada. Confira os dados antes de tentar novamente."
            }
        } else backupMessage = "Importação cancelada."
    }
    val backupLocked = backupBusy || pickerPending
    LaunchedEffect(destination) {
        if (destination == Destination.DATA) restoreAvailable = progressStore.isEmptyForRestore()
    }
    fun go(to: Destination) { lessonId = ""; discipline = ""; screen = to.name }
    BackHandler(destination != Destination.HOME || backupLocked) {
        if (backupLocked) return@BackHandler
        if (lessonId.isNotEmpty()) lessonId = "" else if (discipline.isNotEmpty()) discipline = "" else go(Destination.HOME)
    }
    MaterialTheme(colorScheme = if (dark) Night else Day) {
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(colors.surface, colors.background))
                ).safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("PYTHOTECA", style = MaterialTheme.typography.titleLarge, color = colors.primary)
                if (destination != Destination.HOME && lessonId.isEmpty()) {
                    TextButton(enabled = !backupLocked, onClick = {
                        if (discipline.isNotEmpty()) discipline = "" else go(Destination.HOME)
                    }) { Text(if (discipline.isNotEmpty()) "Voltar à biblioteca" else "Voltar ao início") }
                }
                if ((destination == Destination.LIBRARY || destination == Destination.TRAIL) && lessonId.isNotEmpty()) {
                    Box(Modifier.weight(1f)) {
                        if (progressStore.schema() == StudyProgress.Schema.UNSUPPORTED) {
                            Column {
                                Text("Versão dos dados de estudo incompatível. Nenhum dado será alterado.", color = colors.error)
                                TextButton(onClick = { lessonId = "" }) { Text("Voltar às aulas") }
                            }
                        } else LessonReader(publication, lessonId) { lessonId = "" }
                    }
                } else key(screen, discipline) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (destination) {
                            Destination.HOME -> {
                                Text("Seu espaço de estudos", style = MaterialTheme.typography.headlineSmall)
                                Text(if (publication == null) "Versão experimental · conteúdo ainda não conectado" else "Versão experimental · catálogo autenticado",
                                    style = MaterialTheme.typography.bodyMedium)
                                StudyPanel {
                                    Text("Trilha de estudos", style = MaterialTheme.typography.titleMedium)
                                    Text("Percurso guiado entre disciplinas.")
                                    Button(onClick = { go(Destination.TRAIL) }, modifier = Modifier.fillMaxWidth()) {
                                        Text("Abrir trilha")
                                    }
                                }
                                OutlinedButton(onClick = { go(Destination.LIBRARY) }, modifier = Modifier.fillMaxWidth()) { Text("Biblioteca") }
                                OutlinedButton(onClick = { go(Destination.MULTI) }, modifier = Modifier.fillMaxWidth()) { Text("Multidisciplinas") }
                                OutlinedButton(onClick = { go(Destination.REVIEW) }, modifier = Modifier.fillMaxWidth()) { Text("Revisão") }
                                OutlinedButton(onClick = { go(Destination.LAB) }, modifier = Modifier.fillMaxWidth()) { Text("Laboratórios") }
                                OutlinedButton(onClick = { go(Destination.DATA) }, modifier = Modifier.fillMaxWidth()) { Text("Dados e preferências") }
                            }
                            Destination.LIBRARY -> {
                                Text(if (discipline.isEmpty()) "Biblioteca por disciplina" else discipline,
                                    style = MaterialTheme.typography.headlineSmall)
                                if (discipline.isEmpty()) {
                                    Text(catalogStatus)
                                    OutlinedButton(enabled = !catalogBusy, onClick = onRefreshCatalog) { Text("Atualizar catálogo") }
                                }
                                if (publication == null) Text("Nenhuma aula autenticada disponível.")
                                if (discipline.isEmpty()) disciplines.forEach { name ->
                                    OutlinedButton(onClick = { discipline = name }, modifier = Modifier.fillMaxWidth()) { Text(name) }
                                } else if (publication != null) {
                                    val code = listOf("arquitetura", "portugol", "java", "sistemas_operacionais", "ti", "modelagem_dados", "python").getOrNull(disciplines.indexOf(discipline))
                                    val lessons = publication.catalog.lessons.filter { it.discipline == code }
                                    if (lessons.isEmpty()) Text("Nenhuma aula disponível nesta disciplina.")
                                    lessons.forEach { item ->
                                        OutlinedButton(onClick = { lessonId = item.id }, modifier = Modifier.fillMaxWidth()) { Text(item.title) }
                                    }
                                }
                            }
                            Destination.TRAIL -> GuidedTrailPanel(publication, progressStore, catalogStatus, catalogBusy, onRefreshCatalog) { lessonId = it }
                            Destination.MULTI -> PendingPanel("Multidisciplinas", "Trilhas complementares que integram conhecimentos de várias disciplinas. O acervo ainda não está conectado.")
                            Destination.REVIEW -> ReviewSetup(
                                disciplines = listOf("arquitetura", "portugol", "java", "sistemas_operacionais", "ti", "modelagem_dados", "python").zip(disciplines).toMap(),
                                availableFormats = emptySet(),
                                bankReady = false,
                                onStart = { error("No authenticated review bank connected") }
                            )
                            Destination.LAB -> PendingPanel("Laboratórios", "Os motores estão em validação. A execução de código do estudante ainda não está habilitada.")
                            Destination.DATA -> {
                                Text("Dados e preferências", style = MaterialTheme.typography.headlineSmall)
                                StudyPanel {
                                    Text(if (dark) "Tema escuro" else "Tema claro")
                                    OutlinedButton(onClick = { dark = !dark }) { Text(if (dark) "Usar tema claro" else "Usar tema escuro") }
                                    Text("Progresso armazenado localmente neste aparelho.")
                                    Text("O backup inclui suas respostas em texto não criptografado. Não inclui catálogo, chaves ou cache. Escolha um destino de confiança.")
                                    OutlinedButton(enabled = !backupLocked && progressStore.schema() != StudyProgress.Schema.UNSUPPORTED,
                                        onClick = { confirmBackup = "export" }, modifier = Modifier.fillMaxWidth()) { Text("Exportar progresso") }
                                    OutlinedButton(enabled = !backupLocked && restoreAvailable,
                                        onClick = { confirmBackup = "import" }, modifier = Modifier.fillMaxWidth()) { Text("Importar progresso") }
                                    Text("A importação só é permitida quando não existem registros locais. Não substitui nem mescla dados.")
                                    if (backupBusy) CircularProgressIndicator()
                                    if (backupMessage.isNotEmpty()) Text(backupMessage)
                                    if (confirmBackup.isNotEmpty()) {
                                        val exporting = confirmBackup == "export"
                                        AlertDialog(
                                            onDismissRequest = { confirmBackup = "" },
                                            title = { Text(if (exporting) "Exportar progresso?" else "Importar progresso?") },
                                            text = { Text(if (exporting) "O arquivo terá respostas pessoais sem criptografia. Escolha onde guardá-lo."
                                                else "Selecione somente um backup de confiança. A integridade não comprova a autoria. Seus dados locais não serão substituídos.") },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    confirmBackup = ""
                                                    pickerPending = true
                                                    try {
                                                        if (exporting) exportPicker.launch("pythoteca-progresso.pythprg")
                                                        else importPicker.launch(arrayOf("*/*"))
                                                    } catch (_: Exception) {
                                                        pickerPending = false
                                                        backupMessage = "Não foi possível abrir o seletor de arquivos."
                                                    }
                                                }) { Text("Continuar") }
                                            },
                                            dismissButton = { TextButton(onClick = { confirmBackup = "" }) { Text("Cancelar") } }
                                        )
                                    }
                                    if (progressStore.schema() == StudyProgress.Schema.UNSUPPORTED) {
                                        Text("Dados de estudo incompatíveis com esta versão. Atualize o aplicativo; os registros foram preservados.", color = colors.error)
                                    } else if (progressStore.hasRecoveryWarnings()) {
                                        Text("Alguns registros locais estavam inválidos. Os valores originais detectados foram preservados para recuperação futura.", color = colors.error)
                                    }
                                }
                            }
                        }
                    }
                }
                if (destination == Destination.HOME) {
                    HorizontalDivider()
                    Text("Diagnóstico experimental", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onPing, modifier = Modifier.weight(1f)) { Text(status) }
                        Button(onClick = onPython, modifier = Modifier.weight(1f)) { Text("Testar Python") }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().background(colors.surface.copy(alpha = .88f), shape)
        .border(1.dp, colors.outline.copy(alpha = .55f), shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun PendingPanel(title: String, description: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
    StudyPanel { Text(description) }
}
