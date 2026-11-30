package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.catalog.BoundCatalogHttp
import br.com.pythoteca.experimental.reader.catalog.CatalogCache
import br.com.pythoteca.experimental.reader.catalog.CatalogDiscovery
import java.io.IOException
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.math.BigInteger

/** Only a build-provisioned public key may authorize a publication. No key from the network. */
internal class CatalogBootstrap(context: Context) {
    private val app = context.applicationContext
    private val discovery = BoundCatalogHttp.discovery()

    private fun cache(): CatalogCache? {
        val assets = app.assets
        if ("catalog-trust.der" !in (assets.list("") ?: emptyArray())) return null
        val bytes = assets.open("catalog-trust.der").use { stream ->
            val out = ByteArray(1025)
            var offset = 0
            while (offset < out.size) {
                val n = stream.read(out, offset, out.size - offset)
                if (n < 0) break
                offset += n
            }
            require(offset in 1..1024) { "Invalid public key size" }
            out.copyOf(offset)
        }
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes)) as RSAPublicKey
        require(key.modulus.bitLength() == 3072 && key.publicExponent == BigInteger.valueOf(65537))
        return CatalogCache(app.noBackupFilesDir.resolve("authenticated-catalog-v1").toPath(), key, 1L)
    }

    fun cached(): CatalogDiscovery.Publication? = cache()?.let { discovery.loadPublication(it) }

    fun refresh(): CatalogDiscovery.Publication? = cache()?.let { discovery.refresh(it) }
}
