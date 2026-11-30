package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

public final class CatalogDiscoveryTest {
    private static final String A="a".repeat(40), B="b".repeat(40);
    static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    interface Action { void run() throws Exception; }
    static void reject(Action action) throws Exception {
        try { action.run(); } catch(IOException | IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid publication accepted");
    }
    static final class Fixture implements CatalogTransport.Fetcher {
        final Map<URI,byte[]> files=new HashMap<>();
        final List<URI> requests=new ArrayList<>();
        @Override public byte[] get(URI uri,int max,boolean exact) throws IOException {
            requests.add(uri);
            byte[] data=files.get(uri);
            if(data==null || data.length>max || (exact && data.length!=max))
                throw new IOException("Missing or invalid fixture");
            return data.clone();
        }
        void pointer(String rev) { files.put(CatalogDiscovery.POINTER,bytes(rev+"\n")); }
        void snapshot(String rev,long gen,byte[] index,byte[] lesson,KeyPair key) throws Exception {
            CatalogTransport t=new CatalogTransport(rev,this);
            byte[] manifest=CatalogCacheTest.manifest(gen,index);
            files.put(t.uri("manifest.bin"),manifest);
            files.put(t.uri("manifest.sig"),CatalogCacheTest.sign(key,manifest));
            files.put(t.uri("modules/index.json"),index);
            files.put(t.uri("modules/aula101.json"),lesson);
        }
    }
    public static void main(String[] args) throws Exception {
        check(CatalogDiscovery.revision(bytes(A+"\n")).equals(A));
        for(String invalid:new String[]{A,A+"\r\n",A+"\n\n",A.toUpperCase()+"\n",
            "https://example.com/\n","../main\n","g".repeat(40)+"\n","a".repeat(39)+"\n"})
            reject(() -> CatalogDiscovery.revision(bytes(invalid)));
        reject(() -> CatalogDiscovery.revision(null));
        Path root=Files.createTempDirectory("discovery-test");
        try {
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA"); gen.initialize(3072);
            KeyPair key=gen.generateKeyPair();
            byte[] lesson=bytes("{\"schema_version\":2,\"id\":\"aula101\",\"discipline\":\"arquitetura\",\"title\":\"Fixture\",\"subtitle\":\"Test\",\"objectives\":\"o\",\"source\":\"s\",\"chapters\":[{\"title\":\"c\",\"text\":\"t\",\"example\":\"e\"}],\"exercises\":[]}");
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(lesson));
            byte[] index=bytes("{\"schema_version\":2,\"lessons\":[{\"id\":\"aula101\",\"title\":\"Fixture\",\"subtitle\":\"Test\",\"discipline\":\"arquitetura\",\"sha256\":\""+hash+"\",\"bytes\":"+lesson.length+"}]}");
            Fixture f=new Fixture();
            f.snapshot(A,10,index,lesson,key);
            f.snapshot(B,11,index,lesson,key);
            f.pointer(A);
            CatalogCache cache=new CatalogCache(root,key.getPublic(),9);
            CatalogDiscovery discovery=new CatalogDiscovery(f);
            CatalogDiscovery.Publication first=discovery.refresh(cache);
            check(first.revision.equals(A) && first.catalog.state.generation==10);
            CatalogTransport ta=new CatalogTransport(A,f), tb=new CatalogTransport(B,f);
            check(f.requests.equals(List.of(CatalogDiscovery.POINTER,ta.uri("manifest.bin"),
                ta.uri("manifest.sig"),ta.uri("modules/index.json"))));
            f.pointer(B);
            check(Arrays.equals(first.lesson("aula101"),lesson));
            check(first.studyLesson("aula101").chapters.get(0).text.equals("t"));
            check(f.requests.get(f.requests.size()-1).equals(ta.uri("modules/aula101.json")));
            int count=f.requests.size();
            reject(() -> first.lesson("../manifest.bin"));
            check(f.requests.size()==count);
            CatalogDiscovery.Publication next=discovery.refresh(cache);
            check(next.revision.equals(B) && next.catalog.state.generation==11);
            check(Arrays.equals(next.lesson("aula101"),lesson));
            int beforeReopen=f.requests.size();
            CatalogDiscovery.Publication restored=new CatalogDiscovery(f).loadPublication(new CatalogCache(root,key.getPublic(),9));
            check(restored!=null && restored.revision.equals(B) && restored.catalog.state.generation==11);
            check(f.requests.size()==beforeReopen);
            check(Arrays.equals(restored.lesson("aula101"),lesson));
            check(restored.studyLesson("aula101").id.equals("aula101"));
            check(f.requests.get(f.requests.size()-1).equals(tb.uri("modules/aula101.json")));
            f.files.put(tb.uri("modules/aula101.json"),bytes("damaged lesson"));
            reject(() -> next.lesson("aula101"));
            reject(() -> next.studyLesson("aula101"));
            int denied=f.requests.size();
            reject(() -> next.studyLesson("../manifest.bin"));
            check(f.requests.size()==denied);
            f.pointer(A);
            reject(() -> discovery.refresh(cache));
            check(cache.load().state.generation==11);
            f.pointer(B);
            f.files.put(tb.uri("manifest.sig"),new byte[384]);
            reject(() -> discovery.refresh(cache));
            check(cache.load().state.generation==11);
            f.files.put(CatalogDiscovery.POINTER,bytes("bad"));
            count=f.requests.size();
            reject(() -> discovery.refresh(cache));
            check(f.requests.size()==count+1);
            f.files.remove(CatalogDiscovery.POINTER);
            reject(() -> discovery.refresh(cache));
            check(cache.load().state.generation==11);
            System.out.println("CATALOG_DISCOVERY_OK");
        } finally {
            try(var paths=Files.walk(root)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}
