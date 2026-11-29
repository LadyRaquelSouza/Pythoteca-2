import br.com.pythoteca.experimental.reader.catalog.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

public final class CatalogPublisher {
    private static byte[] read(Path path, int limit) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected regular file: " + path);
        try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = in.readNBytes(limit + 1);
            if (data.length == 0 || data.length > limit) throw new IOException("Invalid file size: " + path);
            return data;
        }
    }

    private static Path modules(Path root) throws IOException {
        Path dir = root.resolve("modules");
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Expected modules directory");
        return dir;
    }

    private static byte[] lesson(Path dir, CatalogMetadata.Lesson lesson) throws IOException {
        byte[] data = read(dir.resolve(lesson.id + ".json"), lesson.bytes);
        if (!lesson.matches(data)) throw new IOException("Lesson mismatch: " + lesson.id);
        return data;
    }

    static void prepare(Path source, Path destination, long generation) throws Exception {
        if (generation <= 0) throw new IllegalArgumentException("Generation must be positive");
        Path root = source.toRealPath();
        Path parent = destination.toAbsolutePath().normalize().getParent().toRealPath();
        Path target = parent.resolve(destination.getFileName());
        if (target.startsWith(root)) throw new IOException("Staging must be outside source");
        Path dir = modules(root);
        byte[] index = read(dir.resolve("index.json"), CatalogJson.MAX_INDEX_BYTES);
        var lessons = CatalogJson.decode(index);
        if (lessons.isEmpty()) throw new IOException("Refusing empty publication");
        byte[] manifest = ByteBuffer.allocate(CatalogTrust.MANIFEST_BYTES)
            .put("PYTHCAT2".getBytes(StandardCharsets.US_ASCII)).putLong(generation)
            .putInt(index.length).put(MessageDigest.getInstance("SHA-256").digest(index)).putLong(0).array();
        Files.createDirectory(target);
        try {
            Path out = Files.createDirectory(target.resolve("modules"));
            for (var entry : lessons)
                Files.write(out.resolve(entry.id + ".json"), lesson(dir,entry), StandardOpenOption.CREATE_NEW);
            Files.write(out.resolve("index.json"),index,StandardOpenOption.CREATE_NEW);
            Files.write(target.resolve("manifest.bin"),manifest,StandardOpenOption.CREATE_NEW);
        } catch (Exception e) {
            try (var paths = Files.walk(target)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
        System.out.println("CATALOG_PREPARED generation=" + generation + " lessons=" + lessons.size());
    }

    static void checkPrepared(Path staging, long generation) throws Exception {
        Path root = staging.toRealPath(), dir = modules(root);
        byte[] index = read(dir.resolve("index.json"), CatalogJson.MAX_INDEX_BYTES);
        var lessons = CatalogJson.decode(index);
        if (generation <= 0 || lessons.isEmpty()) throw new IOException("Invalid publication");
        byte[] expected = ByteBuffer.allocate(CatalogTrust.MANIFEST_BYTES)
            .put("PYTHCAT2".getBytes(StandardCharsets.US_ASCII)).putLong(generation)
            .putInt(index.length).put(MessageDigest.getInstance("SHA-256").digest(index)).putLong(0).array();
        if (!MessageDigest.isEqual(expected, read(root.resolve("manifest.bin"), CatalogTrust.MANIFEST_BYTES)))
            throw new IOException("Manifest does not match reviewed generation and index");
        for (var entry : lessons) lesson(dir,entry);
        System.out.println("CATALOG_SIGN_INPUT_OK generation=" + generation + " lessons=" + lessons.size());
    }

    static void verify(Path staging, Path publicKey, long floor) throws Exception {
        verifyDetached(staging,publicKey,floor,staging.resolve("manifest.sig"));
    }

    static void verifyDetached(Path staging, Path publicKey, long floor, Path signature) throws Exception {
        Path root = staging.toRealPath(), dir = modules(root);
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(
            new X509EncodedKeySpec(read(publicKey,4096)));
        var verified = CatalogTrust.verify(key,floor,null,
            read(root.resolve("manifest.bin"),CatalogTrust.MANIFEST_BYTES),
            read(signature,CatalogTrust.SIGNATURE_BYTES),
            read(dir.resolve("index.json"),CatalogJson.MAX_INDEX_BYTES));
        if (verified.lessons.isEmpty()) throw new IOException("Empty publication");
        for (var entry : verified.lessons) lesson(dir,entry);
        System.out.println("CATALOG_PUBLICATION_VERIFIED generation=" + verified.state.generation +
            " lessons=" + verified.lessons.size());
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("check")) {
            checkPrepared(Path.of(args[1]),Long.parseLong(args[2])); return;
        }
        if (args.length == 5 && args[0].equals("verify-detached")) {
            verifyDetached(Path.of(args[1]),Path.of(args[2]),Long.parseLong(args[3]),Path.of(args[4])); return;
        }
        if (args.length != 4) throw new IllegalArgumentException(
            "prepare SOURCE STAGING GENERATION | verify STAGING PUBLIC_KEY_DER MIN_GENERATION");
        long generation = Long.parseLong(args[3]);
        switch (args[0]) {
            case "prepare": prepare(Path.of(args[1]),Path.of(args[2]),generation); break;
            case "verify": verify(Path.of(args[1]),Path.of(args[2]),generation); break;
            default: throw new IllegalArgumentException("Unknown command");
        }
    }
}
