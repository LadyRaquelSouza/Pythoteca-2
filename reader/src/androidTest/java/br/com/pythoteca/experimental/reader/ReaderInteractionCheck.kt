package br.com.pythoteca.experimental.reader

import androidx.activity.compose.setContent
import androidx.compose.foundation.verticalScroll
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import br.com.pythoteca.experimental.reader.catalog.ReaderFixture

object ReaderInteractionCheck {
    @JvmStatic fun run(instrumentation: Instrumentation) {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("study_progress_v1", android.content.Context.MODE_PRIVATE)
        check(prefs.edit().clear().commit())
        ReaderFixture(instrumentation.targetContext).use { fixture ->
            val activity = instrumentation.startActivitySync(
                Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ) as MainActivity
            try {
                instrumentation.runOnMainSync { activity.showStudy(fixture.publication) }
                instrumentation.waitForIdleSync()
                fun node(label: String, actionable: Boolean = false): AccessibilityNodeInfo {
                    val deadline = SystemClock.elapsedRealtime() + 20000
                    var diagnostic = "no active window"
                    var scrolls = 0
                    var polls = 0
                    while (SystemClock.elapsedRealtime() < deadline) {
                        val root = instrumentation.uiAutomation.rootInActiveWindow
                        val nodes = ArrayList<AccessibilityNodeInfo>()
                        fun visit(n: AccessibilityNodeInfo?, depth: Int) {
                            if (n == null || depth > 40 || nodes.size >= 512) return
                            nodes.add(n)
                            for (i in 0 until n.childCount) visit(n.getChild(i), depth + 1)
                        }
                        visit(root, 0)
                        diagnostic = "package=${root?.packageName}; nodes=" + nodes.take(40).joinToString(" | ") {
                            "${it.className}:${it.text}:${it.contentDescription}"
                        }
                        val found = nodes.firstOrNull {
                            it.isVisibleToUser && (it.text?.toString() == label || it.contentDescription?.toString() == label)
                        }
                        if (found != null) {
                            if (!actionable) return found
                            var candidate: AccessibilityNodeInfo? = found
                            while (candidate != null) {
                                if (candidate.isVisibleToUser && candidate.isEnabled && candidate.isClickable) return candidate
                                candidate = candidate.parent
                            }
                        }
                        if (++polls % 5 == 0 && scrolls < 8) {
                            val scroll = nodes.firstOrNull { it.isVisibleToUser && it.isScrollable }
                            if (scroll != null) {
                                val action = if (scrolls < 4) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                                scroll.performAction(action)
                                scrolls++
                                SystemClock.sleep(350)
                            }
                        }
                        SystemClock.sleep(100)
                    }
                    error("Reader UI missing: $label; $diagnostic")
                }
                fun click(label: String) {
                    instrumentation.waitForIdleSync()
                    // Compose may replace a semantics node between lookup and action.
                    // Reacquire only after a rejected action; never repeat an accepted click.
                    repeat(3) { attempt ->
                        val n = node(label, actionable = true)
                        if (n.refresh() && n.isVisibleToUser && n.isEnabled && n.isClickable &&
                            n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            instrumentation.waitForIdleSync()
                            return
                        }
                        android.util.Log.w("PythotecaProbe", "Reader UI action rejected: $label; attempt=${attempt + 1}")
                        SystemClock.sleep(200)
                        instrumentation.waitForIdleSync()
                    }
                    error("Reader UI rejected click after fresh node retries: $label")
                }
                click("Revisão")
                node("● Recuperar conhecimentos")
                click("○ Diagnóstico")
                node("● Diagnóstico")
                node("Pode incluir conhecimentos ainda não estudados. Não mede esquecimento.")
                click("Aumentar")
                node("Quantidade máxima: 7 atividades")
                node("Banco de revisão autenticado ainda indisponível.")
                val start = node("Iniciar revisão")
                // Text descendants may report enabled even when their enclosing button is disabled.
                // Inspect the action chain, not the enabled flag of a non-interactive label.
                var candidate: AccessibilityNodeInfo? = start
                val chain = mutableListOf<String>()
                while (candidate != null) {
                    val n = candidate
                    chain.add("${n.className}:enabled=${n.isEnabled}:clickable=${n.isClickable}:actions=${n.actionList}")
                    check(!(n.isEnabled && (n.isClickable ||
                        n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }))) {
                        "Review start exposes an enabled click action: $chain"
                    }
                    candidate = n.parent
                }
                android.util.Log.i("PythotecaProbe", "REVIEW_START_BLOCKED: $chain")
                click("Voltar ao início")
                click("Biblioteca")
                click("Arquitetura de Computadores")
                fixture.damaged.set(true)
                click("Aula sintética")
                node("Não foi possível carregar uma aula válida.")
                fixture.damaged.set(false)
                click("Tentar novamente")
                node("Capítulo 1 de 2")
                node("Primeiro capítulo")
                click("Próximo")
                node("Capítulo 2 de 2")
                node("Segundo capítulo")
                click("Anterior")
                node("Capítulo 1 de 2")
                click("Abrir exercícios")
                node("Exercício 1 de 1")
                click("○ Alternativa errada")
                node("● Alternativa errada")
                click("Conferir resposta")
                node("Resposta incorreta. Você pode tentar novamente.")
                click("○ Alternativa certa")
                node("● Alternativa certa")
                click("Conferir resposta")
                node("Resposta correta")
                click("Todos")
                node("Exercício 1 de 2")
                click("Próximo")
                node("Questão discursiva")
                click("Voltar aos capítulos")
                node("Capítulo 1 de 2")
                click("Abrir exercícios")
                node("Resposta correta")
                val restored = StudyProgress(context).load("aula101", "01")
                check(restored.answer == "b" && restored.submitted && restored.attempts == 2 && restored.correct == 1)
                val events = StudyProgress(context).history("aula101", "01")
                check(events.size == 2 && events[0].answer == "a" && !events[0].correct &&
                    events[1].answer == "b" && events[1].correct && events.all { it.timestamp > 0 })
                val receipt = prefs.getString("write_receipt", null)
                check(!receipt.isNullOrBlank())
                check(StudyProgress(context).submitQuiz("aula101", "01", "b", true) == restored)
                check(prefs.getString("write_receipt", null) != receipt)
                check(StudyProgress(context).history("aula101", "01") == events)
                val draft = StudyProgress.Record(answer = "Resposta de teste", reviewed = true)
                check(StudyProgress(context).saveReviewed("aula101", "02", draft))
                check(StudyProgress(context).load("aula101", "02") == draft)
                check(StudyProgress(context).load("aula102", "02") == StudyProgress.Record())
                click("Voltar aos capítulos")
                val lesson = fixture.publication.studyLesson("aula101")
                val store = StudyProgress(context)
                check(!store.status(lesson).readingDone && !store.status(lesson).completed)
                check(store.status(lesson).essentialDone == 1 && store.status(lesson).essentialTotal == 1)
                check(!store.markCompleted(lesson))
                check(store.markReading(lesson, true))
                check(store.markCompleted(lesson))
                check(StudyProgress(context).status(lesson).completed)
                check(store.reopen(lesson))
                check(!store.status(lesson).completed)
                click("Próximo")
                node("Capítulo 2 de 2")
                click("Voltar às aulas")
                node("Aula sintética")
                click("Aula sintética")
                node("Capítulo 2 de 2")
                click("Progresso da aula")
                node("Essenciais concluídos: 1 de 1")
                click("Concluir aula")
                node("Aula concluída")
                click("Reabrir aula")
                click("Voltar aos capítulos")
                click("Voltar às aulas")
                node("Aula sintética")
                // Complete in the library, observe in the guided path, then reopen there.
                check(store.markCompleted(lesson))
                click("Voltar à biblioteca")
                click("Voltar ao início")
                click("Abrir trilha")
                node("1 de 45 aulas concluídas")
                node("aula401")
                node("Aula ausente da publicação autenticada. Não será ignorada automaticamente.")
                click("Etapa 1 · Fundamentos e ambiente (1/6)")
                node("Concluída · Aula sintética")
                click("Abrir Aula sintética")
                node("Capítulo 2 de 2")
                click("Progresso da aula")
                node("Aula concluída")
                click("Reabrir aula")
                click("Voltar aos capítulos")
                click("Voltar às aulas")
                node("0 de 45 aulas concluídas")
                click("Continuar trilha")
                node("Capítulo 2 de 2")
                click("Voltar às aulas")
                check(!store.status(lesson).completed)
                click("Voltar ao início")
                click("Biblioteca")
                click("Arquitetura de Computadores")
                click("Aula sintética")
                node("Capítulo 2 de 2")
                click("Progresso da aula")
                node("Essenciais concluídos: 1 de 1")
                click("Concluir aula")
                node("Aula concluída")
                click("Reabrir aula")
                click("Voltar aos capítulos")
                click("Voltar às aulas")
                android.util.Log.i("PythotecaProbe", "STUDY_GUIDED_UI_OK")
                // Inject damage only into synthetic fixture records, after UI checks.
                check(prefs.edit().putString("aula999:01", "{broken")
                    .putString("history:aula999:01", "[broken")
                    .putString("lesson:aula101:chapter", "bad-type")
                    .putString("aula999:02", """{"answer":"b","submitted":true,"reviewed":false,"attempts":1,"correct":2}""")
                    .commit())
                val recovery = StudyProgress(context)
                check(recovery.load("aula999", "01") == StudyProgress.Record())
                check(recovery.load("aula999", "02") == StudyProgress.Record())
                check(recovery.history("aula999", "01").isEmpty())
                check(recovery.chapter(lesson) == 0)
                check(recovery.hasRecoveryWarnings())
                check(prefs.getString("invalid:aula999:01", null) == "{broken")
                check(prefs.getString("invalid:history:aula999:01", null) == "[broken")
                check(prefs.getString("invalid:lesson:aula101:chapter", null) == "bad-type")
                check(recovery.load("aula101", "01") == restored)
                val repaired = recovery.submitQuiz("aula999", "01", "a", true)
                check(repaired.submitted && repaired.correct == 1)
                check(prefs.getString("invalid:aula999:01", null) == "{broken")
                check(StudyProgress(context).load("aula999", "01") == repaired)
                // Isolated synthetic session, never exposed through production navigation.
                val quiz = br.com.pythoteca.experimental.reader.catalog.ReviewBank.Activity(
                    "rev-0001", "Revisão sintética", listOf("aula101"), listOf("arquitetura"),
                    "arquitetura", listOf("Objetivo"), "teste", 1, "quiz", "Escolha uma opção",
                    listOf("Pista sintética"), "Referência sintética", "Feedback sintético", 2,
                    listOf(br.com.pythoteca.experimental.reader.catalog.ReviewBank.Option("a", "Errada"),
                        br.com.pythoteca.experimental.reader.catalog.ReviewBank.Option("b", "Certa")), "b")
                val text = br.com.pythoteca.experimental.reader.catalog.ReviewBank.Activity(
                    "rev-0002", "Discursiva sintética", listOf("aula101"), listOf("arquitetura"),
                    "arquitetura", listOf("Objetivo"), "teste", 1, "text", "Explique o conceito",
                    emptyList(), "Referência discursiva", "Feedback discursivo", 3, emptyList(), null)
                val review = ReviewController(listOf(quiz,text), ReviewSession.Purpose.RECOVERY)
                var closed = false
                instrumentation.runOnMainSync {
                    activity.setContent {
                        androidx.compose.material3.MaterialTheme {
                            androidx.compose.foundation.layout.Column(
                                modifier = androidx.compose.ui.Modifier.verticalScroll(
                                    androidx.compose.foundation.rememberScrollState())
                            ) {
                                ReviewResolution(review) { closed = true }
                            }
                        }
                    }
                }
                node("Atividade 1 de 2")
                fun protectedContentAbsent() {
                    instrumentation.waitForIdleSync()
                    fun inspect(n: AccessibilityNodeInfo?, depth: Int) {
                        if (n == null || depth > 40) return
                        val labels = listOf(n.text?.toString(),n.contentDescription?.toString())
                        check(labels.none { it in setOf("Consultar referência","Referência sintética",
                            "Referência discursiva","Feedback sintético","Feedback discursivo","Mostrar próxima pista",
                            "Registrar autoavaliação") }) { "Protected review content exposed: $labels" }
                        for (i in 0 until n.childCount) inspect(n.getChild(i),depth+1)
                    }
                    inspect(instrumentation.uiAutomation.rootInActiveWindow,0)
                }
                protectedContentAbsent()
                click("○ Errada")
                click("Conferir resposta")
                node("Resposta incorreta. A referência permanece bloqueada.")
                protectedContentAbsent()
                click("Tentar novamente")
                click("○ Certa")
                click("Conferir resposta")
                node("Resposta correta")
                click("Mostrar próxima pista")
                node("Pista 1: Pista sintética")
                click("Consultar referência")
                node("Referência sintética")
                click("Próxima")
                node("Atividade 2 de 2")
                node("Resposta em rascunho. Avaliação discursiva ainda indisponível.")
                protectedContentAbsent()
                click("Anterior")
                node("● Certa")
                node("Resposta correta")
                click("Finalizar sessão")
                click("Continuar revisando")
                node("Atividade 1 de 2")
                click("Finalizar sessão")
                click("Confirmar encerramento")
                node("Resumo da sessão")
                node("Acertos objetivos: 1")
                node("Não respondidas: 1")
                node("Com assistência: 1")
                click("Encerrar resumo")
                instrumentation.runOnMainSync { check(closed && review.finished) }
                android.util.Log.i("PythotecaProbe", "REVIEW_RESOLUTION_UI_OK")
                android.util.Log.i("PythotecaProbe", "STUDY_READER_UI_OK")
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
                check(prefs.edit().clear().commit())
            }
        }
    }
}
