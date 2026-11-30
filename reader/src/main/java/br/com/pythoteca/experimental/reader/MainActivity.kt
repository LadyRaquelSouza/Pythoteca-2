package br.com.pythoteca.experimental.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf

class MainActivity : ComponentActivity() {
    private val status = mutableStateOf("Testar IPC")
    private lateinit var client: ProbeClient
    private val publication = mutableStateOf<br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery.Publication?>(null)
    internal fun showStudy(value: br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery.Publication?) {
        publication.value = value
    }
    override fun onDestroy() { client.close(); super.onDestroy() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = ProbeClient(this) { status.value = it }
        setContent { StudyShell(status.value, { client.start() }, { client.start(true) }, publication.value) }
    }
}
