package br.com.pythoteca.experimental.reader.catalog;

import java.net.InetAddress;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.Authenticator;
import okhttp3.CookieJar;
import okhttp3.OkHttpClient;

public final class AndroidBoundHttpCheck {
    private static void check(boolean value) { if (!value) throw new AssertionError("Bound HTTP policy failed"); }

    public static void run() throws Exception {
        InetAddress publicIp=InetAddress.getByAddress(new byte[]{(byte)185,(byte)199,108,(byte)133});
        InetAddress privateIp=InetAddress.getByAddress(new byte[]{127,0,0,1});
        AtomicInteger calls=new AtomicInteger();
        OkHttpClient good=BoundCatalogHttp.client(host -> {
            calls.incrementAndGet(); return Collections.singletonList(publicIp);
        });
        check(good.dns().lookup(CatalogTransport.HOST).equals(Collections.singletonList(publicIp)));
        check(calls.get()==1);
        try { good.dns().lookup("example.com"); throw new AssertionError("Unexpected host accepted"); }
        catch(UnknownHostException expected) {}
        check(calls.get()==1);
        OkHttpClient bad=BoundCatalogHttp.client(host -> Arrays.asList(publicIp,privateIp));
        try { bad.dns().lookup(CatalogTransport.HOST); throw new AssertionError("Mixed DNS accepted"); }
        catch(UnknownHostException expected) {}
        check(good.proxy()==Proxy.NO_PROXY && !good.followRedirects() && !good.followSslRedirects());
        check(!good.retryOnConnectionFailure() && good.cache()==null);
        check(good.cookieJar()==CookieJar.NO_COOKIES && good.authenticator()==Authenticator.NONE);
        check(good.callTimeoutMillis()==25000 && good.readTimeoutMillis()==5000);
    }
}
