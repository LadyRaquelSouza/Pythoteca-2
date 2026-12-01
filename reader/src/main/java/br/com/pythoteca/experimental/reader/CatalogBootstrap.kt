package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.catalog.BoundCatalogHttp
import br.com.pythoteca.experimental.reader.catalog.CatalogCache
import br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery
import br.com.pythoteca.experimental.reader.catalog.CatalogTrustBundle

/** Experimental build-provisioned bundle only; no key from the network. */
internal class CatalogBootstrap(context: Context) {
    private val app = context.applicationContext
    private val discovery = BoundCatalogHttp.discovery()

    private fun cache(): CatalogCache? {
        val assets = app.assets
        val names = assets.list("") ?: emptyArray()
        if ("catalog-trust.json" !in names) return null
        require("catalog-trust.der" !in names) { "Ambiguous catalog trust assets" }
        val bytes = assets.open("catalog-trust.json").use { stream ->
            val out = ByteArray(4097)
            var offset = 0
            while (offset < out.size) {
                val n = stream.read(out, offset, out.size - offset)
                if (n < 0) break
                require(n > 0) { "Invalid trust asset stream" }
                offset += n
            }
            require(offset in 1..4096) { "Invalid trust bundle size" }
            out.copyOf(offset)
        }
        val bundle = CatalogTrustBundle.decode(bytes)
        // Experimental assets must never enable a release build.
        require(BuildConfig.DEBUG) { "Experimental trust bundle in release build" }
        // Keep the existing cache path. Do not silently erase state on rotation.
        return CatalogCache(app.noBackupFilesDir.resolve("authenticated-catalog-v1").toPath(), bundle)
    }

    fun cached(): CatalogDiscovery.Publication? = cache()?.let { discovery.loadPublication(it) }

    fun refresh(): CatalogDiscovery.Publication? = cache()?.let { discovery.refresh(it) }
}
