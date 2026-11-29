package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.List;
import okhttp3.Dns;

public final class AndroidCatalogNetworkCheck {
    private static final String REVISION = "b327b53bbf36a0c4d66583963105cd5c1c3b82c4";
    private static final String INDEX_SHA256 = "63c15da4aa19048e52bda811e08c1f05e2a040ed7bdcb57d6183a6122572e265";
    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(Character.forDigit((b >>> 4) & 15,16)).append(Character.forDigit(b & 15,16));
        return out.toString();
    }
    public static void run() throws Exception {
        CatalogTransport transport = BoundCatalogHttp.create(REVISION);
        byte[] index = BoundCatalogHttp.fetch(BoundCatalogHttp.client(Dns.SYSTEM),
            transport.uri("modules/index.json"),CatalogJson.MAX_INDEX_BYTES,false);
        if (!INDEX_SHA256.equals(hex(MessageDigest.getInstance("SHA-256").digest(index))))
            throw new AssertionError("Pinned experimental index mismatch");
        List<CatalogMetadata.Lesson> lessons = CatalogJson.decode(index);
        if (lessons.size()!=45) throw new AssertionError("Unexpected pinned lesson count");
        CatalogMetadata.Lesson selected = null;
        for (CatalogMetadata.Lesson item : lessons) if (item.id.equals("aula101")) selected=item;
        if (selected==null) throw new AssertionError("Expected pinned lesson missing");
        transport.lesson(selected);
        try {
            BoundCatalogHttp.fetch(BoundCatalogHttp.client(Dns.SYSTEM),
                transport.uri("modules/aula99999999.json"),4096,false);
            throw new AssertionError("Missing lesson accepted");
        } catch (BoundCatalogHttp.HttpStatusException expected) {
            if (expected.status!=404) throw expected;
        }
    }
}
