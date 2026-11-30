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
                Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as MainActivity
            try {
                instrumentation.runOnMainSync { activity.showStudy(fixture.publication) }
                fun node(label: String): AccessibilityNodeInfo {
                    val deadline = SystemClock.elapsedRealtime() + 12000
                    while (SystemClock.elapsedRealtime() < deadline) {
                        val root = instrumentation.uiAutomation.rootInActiveWindow
                        val found = root?.findAccessibilityNodeInfosByText(label)?.firstOrNull {
                            it.text?.toString() == label || it.contentDescription?.toString() == label
                        }
                        if (found != null) return found
                        SystemClock.sleep(100)
                    }
                    error("Reader UI missing: $label")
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
                click("Voltar às aulas")
                node("Aula sintética")
                android.util.Log.i("PythotecaProbe", "STUDY_READER_UI_OK")
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        }
    }
}
