package br.com.pythoteca.experimental.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val status = mutableStateOf("Testar IPC")
    private lateinit var client: ProbeClient
    private val publication = mutableStateOf<CatalogDiscovery.Publication?>(null)
    private val catalogStatus = mutableStateOf("Verificando catálogo local")
    private val catalogBusy = mutableStateOf(false)
    private val catalogWorker = Executors.newSingleThreadExecutor()
    private lateinit var bootstrap: CatalogBootstrap
    private var fixtureOverride = false

    internal fun showStudy(value: CatalogDiscovery.Publication?) {
        fixtureOverride = true
        publication.value = value
        catalogStatus.value = "Publicação de instrumentação"
    }

    private fun loadCatalog(refresh: Boolean) {
        if (catalogBusy.value || fixtureOverride) return
        catalogBusy.value = true
        catalogStatus.value = if (refresh) "Verificando publicação online" else "Verificando catálogo local"
        catalogWorker.execute {
            val result = runCatching { if (refresh) bootstrap.refresh() else bootstrap.cached() }
            runOnUiThread {
                if (isDestroyed || fixtureOverride) return@runOnUiThread
                catalogBusy.value = false
                result.fold(onSuccess = { next ->
                    if (next != null) publication.value = next
                    catalogStatus.value = if (next != null) "Catálogo autenticado disponível"
                        else if (publication.value != null) "Catálogo anterior preservado"
                        else "Nenhuma publicação autenticada disponível"
                }, onFailure = {
                    catalogStatus.value = if (publication.value != null) "Atualização falhou; catálogo anterior preservado"
                        else "Não foi possível verificar o catálogo"
                })
            }
        }
    }

    override fun onDestroy() {
        catalogWorker.shutdownNow()
        client.close()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = ProbeClient(this) { status.value = it }
        bootstrap = CatalogBootstrap(this)
        setContent { StudyShell(status.value, { client.start() }, { client.start(true) }, publication.value,
            catalogStatus.value, catalogBusy.value, { loadCatalog(true) }) }
        loadCatalog(false)
    }
}
