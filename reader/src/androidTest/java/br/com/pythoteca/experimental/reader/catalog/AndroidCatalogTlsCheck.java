package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.SocketPolicy;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

/** Test-only loopback CA and DNS; no production trust configuration is modified. */
public final class AndroidCatalogTlsCheck {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void run() throws Exception {
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127,0,0,1});
        HeldCertificate ca = new HeldCertificate.Builder().certificateAuthority(0)
            .commonName("Disposable Pythoteca test CA").build();
        HeldCertificate leaf = new HeldCertificate.Builder().commonName("localhost")
            .addSubjectAlternativeName("localhost").signedBy(ca).build();
        HandshakeCertificates serverTls = new HandshakeCertificates.Builder()
            .heldCertificate(leaf,ca.certificate()).build();
        HandshakeCertificates testTrust = new HandshakeCertificates.Builder()
            .addTrustedCertificate(ca.certificate()).build();

        OkHttpClient base = BoundCatalogHttp.client(host -> {
            throw new AssertionError("Production DNS must not be used by loopback fixture");
        });
        OkHttpClient system = base.newBuilder()
            .dns(host -> Collections.singletonList(loopback)).build();
        OkHttpClient trusted = system.newBuilder()
            .sslSocketFactory(testTrust.sslSocketFactory(),testTrust.trustManager()).build();

        try (MockWebServer server = new MockWebServer()) {
            server.useHttps(serverTls.sslSocketFactory(),false);
            server.start(loopback,0);
            URI local = URI.create("https://localhost:" + server.getPort() + "/probe");
            URI wrong = URI.create("https://wrong.invalid:" + server.getPort() + "/probe");
            // TLS failures happen before HTTP; queue only the control response.
            try {
                BoundCatalogHttp.fetch(system,local,32,false);
                throw new AssertionError("Untrusted CA accepted");
            } catch (SSLHandshakeException expected) {}
            try {
                BoundCatalogHttp.fetch(trusted,wrong,32,false);
                throw new AssertionError("Incorrect hostname accepted");
            } catch (SSLPeerUnverifiedException expected) {}
            check(server.getRequestCount()==0,"HTTP reached server after failed TLS");
            server.enqueue(new MockResponse().setBody("ok"));
            byte[] good = BoundCatalogHttp.fetch(trusted,local,2,true);
            check(good.length==2 && good[0]=='o' && good[1]=='k',"Positive TLS control failed");

            int before = server.getRequestCount();
            server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location",local.toString()));
            try {
                BoundCatalogHttp.fetch(trusted,local,32,false);
                throw new AssertionError("Redirect accepted");
            } catch (BoundCatalogHttp.HttpStatusException expected) {
                check(expected.status==302,"Incorrect redirect status");
            }
            check(server.getRequestCount()==before+1,"Redirect followed");
            server.enqueue(new MockResponse().setHeader("Content-Encoding","gzip").setBody("not gzip"));
            try {
                BoundCatalogHttp.fetch(trusted,local,32,false);
                throw new AssertionError("Unexpected encoding accepted");
            } catch (IOException expected) {
                check("Unexpected content encoding".equals(expected.getMessage()),"Wrong encoding failure");
            }

            // Drain prior HTTP request records so the next record proves the pending call reached the server.
            for (int i=0;i<3;i++) check(server.takeRequest(2,TimeUnit.SECONDS)!=null,"Missing control request");
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            Call call = trusted.newCall(new Request.Builder().url(local.toString()).build());
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<IOException> failure = new AtomicReference<>();
            call.enqueue(new Callback() {
                @Override public void onFailure(Call c, IOException e) { failure.set(e); done.countDown(); }
                @Override public void onResponse(Call c, Response response) { response.close(); done.countDown(); }
            });
            try {
                check(server.takeRequest(3,TimeUnit.SECONDS)!=null,"Pending call never reached server");
                call.cancel();
                check(done.await(3,TimeUnit.SECONDS),"Cancellation callback did not arrive");
                check(call.isCanceled() && failure.get()!=null,"Cancelled call succeeded");
            } finally { call.cancel(); }
        } finally {
            trusted.connectionPool().evictAll();
            system.connectionPool().evictAll();
            base.dispatcher().executorService().shutdownNow();
        }
    }
}
