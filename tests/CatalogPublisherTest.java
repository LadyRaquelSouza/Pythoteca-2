import java.nio.file.*;
import java.security.*;
import java.util.*;

public class CatalogPublisherTest {
    interface Action { void run() throws Exception; }
    static void reject(Action action) throws Exception {
        try { action.run(); } catch (java.io.IOException | IllegalArgumentException expected) { return; }
        throw new AssertionError("Unexpected acceptance");
    }
    static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        if (args.length != 1) return;
        Path source = Path.of(args[0]);
        Path work = Files.createTempDirectory("publisher-test");
        try {
            Path stage = work.resolve("stage");
            byte[] original = Files.readAllBytes(source.resolve("modules/index.json"));
            CatalogPublisher.prepare(source, stage, 12);
            check(Arrays.equals(original, Files.readAllBytes(stage.resolve("modules/index.json"))));
            reject(() -> CatalogPublisher.prepare(source,stage,13));
            reject(() -> CatalogPublisher.prepare(source,work.resolve("zero"),0));
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(3072);
            KeyPair key = generator.generateKeyPair();
            Path pub = work.resolve("public.der");
            Files.write(pub,key.getPublic().getEncoded());
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(key.getPrivate());
            signer.update(Files.readAllBytes(stage.resolve("manifest.bin")));
            Files.write(stage.resolve("manifest.sig"),signer.sign());
            CatalogPublisher.verify(stage,pub,12);
            reject(() -> CatalogPublisher.verify(stage,pub,13));
            Path entry;
            try (var paths = Files.list(stage.resolve("modules"))) {
                entry = paths.filter(p -> !p.getFileName().toString().equals("index.json")).findFirst().orElseThrow();
            }
            byte[] saved=Files.readAllBytes(entry), altered=saved.clone();
            altered[0]^=1;
            Files.write(entry,altered);
            reject(() -> CatalogPublisher.verify(stage,pub,12));
            Path failed=work.resolve("failed");
            reject(() -> CatalogPublisher.prepare(stage,failed,13));
            check(!Files.exists(failed));
            Files.delete(entry);
            reject(() -> CatalogPublisher.verify(stage,pub,12));
            Files.createSymbolicLink(entry,source.toAbsolutePath().resolve("modules").resolve(entry.getFileName()));
            reject(() -> CatalogPublisher.verify(stage,pub,12));
            check(Arrays.equals(original,Files.readAllBytes(source.resolve("modules/index.json"))));
            System.out.println("CATALOG_PUBLISHER_LIBRARY_OK");
        } finally {
            try(var paths=Files.walk(work)) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}
