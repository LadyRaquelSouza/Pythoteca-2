import br.com.pythoteca.experimental.reader.catalog.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

public class CatalogTrustTest {
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static byte[] manifest(long generation, byte[] a, byte[] b) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        return ByteBuffer.allocate(CatalogTrust.MANIFEST_BYTES)
            .put(bytes("PYTHCAT1")).putLong(generation)
            .putInt(a.length).put(sha.digest(a))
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
        byte[] a = bytes("{\"schema_version\":1,\"lessons\":[]}");
        byte[] b = bytes("{\"schema_version\":2,\"lessons\":[]}");
        byte[] m = manifest(10,a,b), sig = sign(key,m);
        var first = CatalogTrust.verify(key.getPublic(),9,null,m,sig,a,b);
        check(first.state.generation == 10 && first.lessons.isEmpty());
        check(CatalogTrust.verify(key.getPublic(),9,first.state,m,sig,a,b).state.generation==10);
        byte[] changedDigest = first.state.digest(); changedDigest[0] ^= 1;
        check(!Arrays.equals(changedDigest,first.state.digest()));
        reject(() -> CatalogTrust.verify(wrong.getPublic(),9,null,m,sig,a,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),11,null,m,sig,a,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,null,a,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,new byte[383],a,b));
        byte[] tampered = m.clone(); tampered[15] ^= 1;
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,tampered,sig,a,b));
        byte[] altered = a.clone(); altered[0] ^= 1;
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,sig,altered,b));
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,m,sig,a,new byte[1]));
        byte[] old = manifest(9,a,b), oldSig = sign(key,old);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,first.state,old,oldSig,a,b));
        byte[] alternate = bytes(new String(b,StandardCharsets.UTF_8)+" ");
        byte[] equivocation = manifest(10,a,alternate), eqSig=sign(key,equivocation);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,first.state,equivocation,eqSig,a,alternate));
        byte[] newer = manifest(11,a,alternate), newerSig=sign(key,newer);
        check(CatalogTrust.verify(key.getPublic(),9,first.state,newer,newerSig,a,alternate).state.generation==11);
        byte[] reserved=m.clone(); reserved[reserved.length-1]=1; byte[] reservedSig=sign(key,reserved);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,null,reserved,reservedSig,a,b));
        byte[] malformed=bytes("not JSON"), malformedManifest=manifest(11,a,malformed), malformedSig=sign(key,malformedManifest);
        reject(() -> CatalogTrust.verify(key.getPublic(),9,first.state,malformedManifest,malformedSig,a,malformed));
        System.out.println("CATALOG_TRUST_OK");
        if(args.length==1) {
            Path root=Path.of(args[0]);
            byte[] realA=Files.readAllBytes(root.resolve("catalog/index.json"));
            byte[] realB=Files.readAllBytes(root.resolve("modules/index.json"));
            byte[] realM=manifest(1,realA,realB);
            var verified=CatalogTrust.verify(key.getPublic(),1,null,realM,sign(key,realM),realA,realB);
            check(verified.lessons.size()==47);
            for(var lesson:verified.lessons) check(lesson.matches(Files.readAllBytes(root.resolve(lesson.path))));
            System.out.println("CATALOG_TRUST_LIBRARY_47_OK");
        }
    }
}
