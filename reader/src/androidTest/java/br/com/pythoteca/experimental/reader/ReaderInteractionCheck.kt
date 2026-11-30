package br.com.pythoteca.experimental.reader

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import br.com.pythoteca.experimental.reader.catalog.ReaderFixture

object ReaderInteractionCheck {
    @JvmStatic fun run(instrumentation: Instrumentation) {
        ReaderFixture(instrumentation.targetContext).use { fixture ->
            val activity = instrumentation.startActivitySync(
                Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ) as MainActivity
            try {
                instrumentation.runOnMainSync { activity.showStudy(fixture.publication) }
                instrumentation.waitForIdleSync()
                fun node(label: String): AccessibilityNodeInfo {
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
                        if (found != null) return found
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
                    var n: AccessibilityNodeInfo? = node(label)
                    while (n != null) {
                        if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
                        n = n.parent
                    }
                    error("Reader UI not clickable: $label")
                }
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
                click("Conferir resposta")
                node("Resposta incorreta. Você pode tentar novamente.")
                click("○ Alternativa certa")
                click("Conferir resposta")
                node("Resposta correta")
                click("Todos")
                node("Exercício 1 de 2")
                click("Próximo")
                node("Questão discursiva")
                click("Voltar aos capítulos")
                node("Capítulo 1 de 2")
                click("Voltar às aulas")
                node("Aula sintética")
                android.util.Log.i("PythotecaProbe", "STUDY_READER_UI_OK")
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        }
    }
}
