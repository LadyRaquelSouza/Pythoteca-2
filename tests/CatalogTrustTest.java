import br.com.pythoteca.experimental.reader.catalog.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

public class CatalogTrustTest {
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static byte[] manifest(long generation, byte[] b) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        return ByteBuffer.allocate(CatalogTrust.MANIFEST_BYTES)
            .put(bytes("PYTHCAT2")).putLong(generation)
            .putInt(b.length).put(sha.digest(b)).putLong(0).array();
    }
    static byte[] sign(KeyPair pair, byte[] m) throws Exception {
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate()); signer.update(m); return signer.sign();
    }
    static void check(boolean b) { if (!b) throw new AssertionError(); }
    static void reject(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Untrusted catalog accepted");
    }
    public static void main(String[] args) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA"); gen.initialize(3072);
        KeyPair key = gen.generateKeyPair(), wrong = gen.generateKeyPair();
        byte[] b = bytes("{\"schema_version\":2,\"lessons\":[]}");
        byte[] m = manifest(10,b), sig = sign(key,m);
        var first = CatalogTrust.verify(key.getPublic(),9,null,m,sig,b);
        check(first.state.generation == 10 && first.lessons.isEmpty());
        check(CatalogTrust.verify(key.getPublic(),9,first.state,m,sig,b).state.generation==10);
        byte[] changedDigest = first.state.digest(); changedDigest[0] ^= 1;
        check(!Arrays.equals(changedDigest,first.state.digest()));
        reject(() -> CatalogTrust.verify(wrong.getPublic(),9,null,m,sig,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),11,null,m,sig,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,null,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,new byte[383],b));
        byte[] tampered = m.clone(); tampered[15] ^= 1;
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,tampered,sig,b));
        byte[] altered = b.clone(); altered[0] ^= 1;
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,sig,altered));
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,sig,new byte[1]));
        byte[] old = manifest(9,b), oldSig = sign(key,old);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,first.state,old,oldSig,b));
        byte[] alternate = bytes(new String(b,StandardCharsets.UTF_8)+" ");
        byte[] equivocation = manifest(10,alternate), eqSig=sign(key,equivocation);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,first.state,equivocation,eqSig,alternate));
        byte[] newer = manifest(11,alternate), newerSig=sign(key,newer);
        check(CatalogTrust.verify(key.getPublic(),9,first.state,newer,newerSig,alternate).state.generation==11);
        byte[] reserved=m.clone(); reserved[reserved.length-1]=1; byte[] reservedSig=sign(key,reserved);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,reserved,reservedSig,b));
        byte[] malformed=bytes("not JSON"), malformedManifest=manifest(11,malformed), malformedSig=sign(key,malformedManifest);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,first.state,malformedManifest,malformedSig,malformed));
        byte[] legacy = ByteBuffer.allocate(96).put(bytes("PYTHCAT1")).array();
        byte[] legacySig = sign(key,legacy);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,legacy,legacySig,b));
        System.out.println("CATALOG_TRUST_OK");
        if(args.length==1) {
            Path root=Path.of(args[0]);
            byte[] realB=Files.readAllBytes(root.resolve("modules/index.json"));
            byte[] realM=manifest(1,realB);
            var verified=CatalogTrust.verify(key.getPublic(),1,null,realM,sign(key,realM),realB);
            check(verified.lessons.size()==45);
            for(var lesson:verified.lessons) check(lesson.matches(Files.readAllBytes(root.resolve(lesson.path))));
            System.out.println("CATALOG_TRUST_LIBRARY_45_OK");
        }
    }
}
