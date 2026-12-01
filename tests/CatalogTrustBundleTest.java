package br.com.pythoteca.experimental.reader.catalog;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Base64;
import java.util.Comparator;

public class CatalogTrustBundleTest {
    static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder();
        for(byte v:bytes) b.append(String.format("%02x",v & 255));
        return b.toString();
    }
    static String hash(byte[] bytes) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    static byte[] bytes(String value) { return value.getBytes(StandardCharsets.US_ASCII); }
    static void rejects(CatalogCacheTest.Action a) throws Exception { CatalogCacheTest.rejects(a); }

    public static void main(String[] args) throws Exception {
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");
        gen.initialize(3072);
        KeyPair key=gen.generateKeyPair();
        byte[] index=CatalogCacheTest.INDEX;
        byte[] m12=CatalogCacheTest.manifest(12,index);
        String json="{\"schema\":1,\"project\":\"pythoteca\",\"purpose\":\"catalog\","
            +"\"environment\":\"test\",\"channel\":\"default\",\"profile\":\"rsa3072-sha256-pkcs1-v1_5\","
            +"\"registry\":\""+ "a".repeat(64)+"\",\"fingerprint\":\""+hash(key.getPublic().getEncoded())+"\","
            +"\"public_der_base64\":\""+Base64.getEncoder().encodeToString(key.getPublic().getEncoded())+"\","
            +"\"minimum_generation\":12,\"minimum_manifest_sha256\":\""+hash(m12)+"\","
            +"\"generation_checkpoint_sha256\":\""+ "b".repeat(64)+"\","
            +"\"trust_history_sha256\":\""+ "c".repeat(64)+"\"}";
        CatalogTrustBundle bundle=CatalogTrustBundle.decode(bytes(json));
        CatalogCacheTest.check(bundle.minimumGeneration==12);
        CatalogCacheTest.check(bundle.key.equals(key.getPublic()));
        rejects(()->CatalogTrustBundle.decode(bytes(json.replace("\"schema\":1","\"schema\":1,\"schema\":1"))));
        rejects(()->CatalogTrustBundle.decode(bytes(json.replace("\"test\"","\"production\""))));
        rejects(()->CatalogTrustBundle.decode(bytes(json.replace(hash(key.getPublic().getEncoded()),"0".repeat(64)))));
        rejects(()->CatalogTrustBundle.decode(bytes(json.replace("\"minimum_generation\":12","\"minimum_generation\":0"))));
        rejects(()->CatalogTrustBundle.decode(bytes(json+"{}")));
        rejects(()->CatalogTrustBundle.decode(new byte[4097]));
        Path root=Files.createTempDirectory("trust-bundle");
        try {
            CatalogCache cache=new CatalogCache(root,bundle);
            byte[] m11=CatalogCacheTest.manifest(11,index);
            rejects(()->cache.install(m11,CatalogCacheTest.sign(key,m11),index));
            byte[] changed=bytes("{\"schema_version\":2,\"lessons\":[]} ");
            byte[] wrong=CatalogCacheTest.manifest(12,changed);
            rejects(()->cache.install(wrong,CatalogCacheTest.sign(key,wrong),changed));
            cache.install(m12,CatalogCacheTest.sign(key,m12),index);
            CatalogCacheTest.check(cache.load().state.generation==12);
            byte[] m13=CatalogCacheTest.manifest(13,index);
            cache.install(m13,CatalogCacheTest.sign(key,m13),index);
            rejects(()->cache.install(m12,CatalogCacheTest.sign(key,m12),index));
            KeyPair other=gen.generateKeyPair();
            String next=json.replace(hash(key.getPublic().getEncoded()),hash(other.getPublic().getEncoded()))
                .replace(Base64.getEncoder().encodeToString(key.getPublic().getEncoded()),
                    Base64.getEncoder().encodeToString(other.getPublic().getEncoded()));
            CatalogCache rotated=new CatalogCache(root,CatalogTrustBundle.decode(bytes(next)));
            rejects(()->rotated.load());
            rejects(()->rotated.install(m13,CatalogCacheTest.sign(other,m13),index));
            CatalogCacheTest.check(cache.load().state.generation==13);
        } finally {
            try(var paths=Files.walk(root)) {
                for(Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println("CATALOG_TRUST_BUNDLE_OK");
    }
}
