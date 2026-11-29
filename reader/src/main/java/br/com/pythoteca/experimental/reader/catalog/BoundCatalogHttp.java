package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.net.Proxy;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

/** Dedicated experimental client. No public arbitrary URL or client configuration. */
public final class BoundCatalogHttp {
    private BoundCatalogHttp() {}

    public static CatalogTransport create(String revision) {
        OkHttpClient client = client(Dns.SYSTEM);
        return new CatalogTransport(revision,(uri,max,exact) -> fetch(client,uri,max,exact));
    }

    public static CatalogDiscovery discovery() {
        OkHttpClient client = client(Dns.SYSTEM);
        return new CatalogDiscovery((uri,max,exact) -> fetch(client,uri,max,exact));
    }

    static OkHttpClient client(Dns resolver) {
        return new OkHttpClient.Builder()
            .dns(host -> {
                if (!CatalogTransport.HOST.equals(host)) throw new UnknownHostException("Unexpected host");
                return CatalogTransport.validatedAddresses(host,resolver.lookup(host));
            })
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE)
            .proxyAuthenticator(Authenticator.NONE)
            .cache(null)
            .connectTimeout(5,TimeUnit.SECONDS)
            .readTimeout(5,TimeUnit.SECONDS)
            .writeTimeout(5,TimeUnit.SECONDS)
            .callTimeout(25,TimeUnit.SECONDS)
            .build();
    }

    static final class HttpStatusException extends IOException {
        final int status;
        HttpStatusException(int status) { super("Unexpected HTTP status: " + status); this.status=status; }
    }

    static byte[] fetch(OkHttpClient client, URI uri, int max, boolean exact) throws IOException {
        Request request = new Request.Builder().url(uri.toString()).get()
            .header("Accept-Encoding","identity").build();
        try (Response response = client.newCall(request).execute()) {
            if (response.handshake()==null) throw new IOException("Missing TLS handshake");
            if (response.code()!=200) throw new HttpStatusException(response.code());
            String encoding=response.header("Content-Encoding");
            if (encoding!=null && !encoding.equalsIgnoreCase("identity"))
                throw new IOException("Unexpected content encoding");
            ResponseBody body=response.body();
            if (body==null) throw new IOException("Missing response body");
            return CatalogTransport.bounded(body.byteStream(),body.contentLength(),max,exact,System.nanoTime());
        }
    }
}
