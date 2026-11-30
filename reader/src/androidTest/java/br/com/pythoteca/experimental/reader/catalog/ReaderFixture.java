package br.com.pythoteca.experimental.reader.catalog;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.net.URI;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ReaderFixture implements AutoCloseable {
    private final Path root;
    public final AtomicBoolean damaged=new AtomicBoolean(false);
    public final CatalogDiscovery.Publication publication;
    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    public ReaderFixture(android.content.Context context) throws Exception {
        root=Files.createTempDirectory(context.getNoBackupFilesDir().toPath(),"reader-fixture");
        try {
            KeyPairGenerator g=KeyPairGenerator.getInstance("RSA"); g.initialize(3072);
            KeyPair key=g.generateKeyPair();
            byte[] lesson=bytes("{\"schema_version\":2,\"id\":\"aula101\",\"discipline\":\"arquitetura\",\"title\":\"Aula sintética\",\"subtitle\":\"Teste\",\"objectives\":\"Objetivo de teste\",\"source\":\"Fonte de teste\",\"chapters\":[{\"title\":\"Primeiro capítulo\",\"text\":\"Texto inicial\",\"example\":\"Exemplo inerte\"},{\"title\":\"Segundo capítulo\",\"text\":\"Texto final\",\"example\":\"\"}],\"exercises\":[{\"id\":\"01\",\"group\":\"teste\",\"title\":\"Questão sintética\",\"prompt\":\"Escolha a alternativa\",\"hint\":\"Pista sintética\",\"explanation\":\"Explicação sintética\",\"mode\":\"quiz\",\"starter\":\"\",\"solution\":\"Solução sintética\",\"expected\":null,\"required\":true,\"options\":[{\"id\":\"a\",\"text\":\"Alternativa errada\"},{\"id\":\"b\",\"text\":\"Alternativa certa\"}],\"answer\":\"b\"},{\"id\":\"02\",\"group\":\"teste\",\"title\":\"Questão discursiva\",\"prompt\":\"Explique o conceito\",\"hint\":\"\",\"explanation\":\"\",\"mode\":\"text\",\"starter\":\"\",\"solution\":\"Modelo de resposta\",\"expected\":null,\"required\":false}]}");
            StringBuilder hash=new StringBuilder();
            for(byte b:MessageDigest.getInstance("SHA-256").digest(lesson)) hash.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            byte[] index=bytes("{\"schema_version\":2,\"lessons\":[{\"id\":\"aula101\",\"discipline\":\"arquitetura\",\"title\":\"Aula sintética\",\"subtitle\":\"Teste\",\"bytes\":"+lesson.length+",\"sha256\":\""+hash+"\"}]}");
            byte[] manifest=AndroidCatalogCacheCheck.manifest(1,index);
            byte[] signature=AndroidCatalogCacheCheck.sign(key,manifest);
            String rev="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
            Map<URI,byte[]> files=new HashMap<>();
            CatalogTransport.Fetcher fetcher=(uri,max,exact)-> {
                byte[] b=files.get(uri);
                if(b==null || b.length>max || (exact && b.length!=max)) throw new IOException("Fixture missing");
                byte[] copy=b.clone();
                if(uri.getPath().endsWith("/aula101.json") && damaged.get()) copy[0]^=1;
                return copy;
            };
            CatalogTransport transport=new CatalogTransport(rev,fetcher);
            files.put(CatalogDiscovery.POINTER,bytes(rev+"\n"));
            files.put(transport.uri("manifest.bin"),manifest);
            files.put(transport.uri("manifest.sig"),signature);
            files.put(transport.uri("modules/index.json"),index);
            files.put(transport.uri("modules/aula101.json"),lesson);
            publication=new CatalogDiscovery(fetcher).refresh(new CatalogCache(root,key.getPublic(),1));
        } catch(Exception e) { close(); throw e; }
    }
    @Override public void close() throws IOException {
        try(var paths=Files.walk(root)) {
            for(Path p:paths.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList())) Files.deleteIfExists(p);
        }
    }
}
