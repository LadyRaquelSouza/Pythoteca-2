package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Comparator;
import java.util.concurrent.*;

public class AndroidCatalogCacheCheck {
    static final byte[] INDEX = "{\"schema_version\":2,\"lessons\":[]}".getBytes(StandardCharsets.UTF_8);
    static byte[] manifest(long generation, byte[] index) throws Exception {
        return ByteBuffer.allocate(CatalogTrust.MANIFEST_BYTES)
            .put("PYTHCAT2".getBytes(StandardCharsets.US_ASCII)).putLong(generation)
            .putInt(index.length).put(MessageDigest.getInstance("SHA-256").digest(index)).putLong(0).array();
    }
    static byte[] sign(KeyPair key, byte[] m) throws Exception {
        Signature s=Signature.getInstance("SHA256withRSA");
        s.initSign(key.getPrivate()); s.update(m); return s.sign();
    }
    static void check(boolean b) { if(!b) throw new AssertionError(); }
    interface Action { void run() throws Exception; }
    static void rejects(Action a) throws Exception {
        try { a.run(); } catch(IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted invalid snapshot");
    }
    public static void run(android.content.Context context) throws Exception {
        Path root=Files.createTempDirectory(context.getNoBackupFilesDir().toPath(),"catalog-test");
        try {
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA"); gen.initialize(3072);
            KeyPair key=gen.generateKeyPair();
            CatalogCache cache=new CatalogCache(root,key.getPublic(),9);
            check(cache.load()==null);
            byte[] m10=manifest(10,INDEX), s10=sign(key,m10);
            byte[] m11=manifest(11,INDEX), s11=sign(key,m11);
            byte[] m12=manifest(12,INDEX), s12=sign(key,m12);
            check(cache.install(m10,s10,INDEX).state.generation==10);
            check(new CatalogCache(root,key.getPublic(),9).load().state.generation==10);
            byte[] bad=s11.clone(); bad[0]^=1;
            rejects(() -> cache.install(m11,bad,INDEX));
            check(cache.load().state.generation==10);
            CatalogCache before=new CatalogCache(root,key.getPublic(),9,committed -> {
                if(!committed) throw new IOException("injected before rename");
            });
            try { before.install(m11,s11,INDEX); throw new AssertionError(); }
            catch(CatalogCache.CommitUncertainException e) { throw new AssertionError(e); }
            catch(IOException expected) {}
            check(cache.load().state.generation==10);
            try(var files=Files.list(root)) { check(files.noneMatch(p -> p.toString().endsWith(".pending"))); }
            CatalogCache after=new CatalogCache(root,key.getPublic(),9,committed -> {
                if(committed) throw new IOException("injected after rename");
            });
            try { after.install(m11,s11,INDEX); throw new AssertionError(); }
            catch(CatalogCache.CommitUncertainException expected) {}
            check(cache.load().state.generation==11);
            rejects(() -> cache.install(m10,s10,INDEX));
            check(cache.install(m11,s11,INDEX).state.generation==11);
            ExecutorService pool=Executors.newFixedThreadPool(2);
            try {
                Future<?> older=pool.submit(() -> {
                    try { new CatalogCache(root,key.getPublic(),9).install(m11,s11,INDEX); }
                    catch(IllegalArgumentException expected) {}
                    catch(IOException e) { throw new CompletionException(e); }
                });
                Future<?> newer=pool.submit(() -> {
                    try { new CatalogCache(root,key.getPublic(),9).install(m12,s12,INDEX); }
                    catch(IOException e) { throw new CompletionException(e); }
                });
                older.get(20,TimeUnit.SECONDS); newer.get(20,TimeUnit.SECONDS);
            } finally { pool.shutdownNow(); }
            check(cache.load().state.generation==12);
            rejects(() -> new CatalogCache(root,key.getPublic(),13).load());
            String a="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
            String b="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
            check(cache.loadStored().revision==null);
            check(cache.install(a,m12,s12,INDEX).revision.equals(a));
            check(new CatalogCache(root,key.getPublic(),9).loadStored().revision.equals(a));
            check(cache.install(m12,s12,INDEX).state.generation==12);
            check(cache.loadStored().revision.equals(a));
            try { before.install(b,m12,s12,INDEX); throw new AssertionError(); }
            catch(CatalogCache.CommitUncertainException e) { throw new AssertionError(e); }
            catch(IOException expected) {}
            check(cache.loadStored().revision.equals(a));
            try { after.install(b,m12,s12,INDEX); throw new AssertionError(); }
            catch(CatalogCache.CommitUncertainException expected) {}
            check(cache.loadStored().revision.equals(b));
            rejects(() -> cache.install(a,m11,s11,INDEX));
            rejects(() -> cache.install("../bad",m12,s12,INDEX));
            check(cache.loadStored().revision.equals(b));
            byte[] saved=Files.readAllBytes(root.resolve("catalog.snapshot"));
            byte[] invalid=saved.clone(); invalid[8]='g';
            Files.write(root.resolve("catalog.snapshot"),invalid);
            try { cache.loadStored(); throw new AssertionError(); } catch(IOException expected) {}
            Files.write(root.resolve("catalog.snapshot"),saved);
            byte[] m13=manifest(13,INDEX),s13=sign(key,m13);
            cache.install(m13,s13,INDEX);
            check(cache.loadStored().revision==null && cache.load().state.generation==13);
            Files.write(root.resolve("catalog.snapshot"),new byte[]{1,2,3});
            try { cache.load(); throw new AssertionError(); } catch(IOException expected) {}
            try { cache.install(m13,s13,INDEX); throw new AssertionError(); } catch(IOException expected) {}
            check(Files.size(root.resolve("catalog.snapshot"))==3);
            android.util.Log.i("PythotecaProbe","CATALOG_ANDROID_CACHE_OK");
        } finally {
            try(var paths=Files.walk(root)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
