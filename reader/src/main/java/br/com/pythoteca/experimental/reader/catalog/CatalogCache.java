package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.security.PublicKey;
import java.util.Objects;

/** Dedicated private directory; callers must not modify its files directly. */
public final class CatalogCache {
    private static final int HEADER = CatalogTrust.MANIFEST_BYTES + CatalogTrust.SIGNATURE_BYTES;
    private static final int MAX_BYTES = HEADER + CatalogJson.MAX_INDEX_BYTES;
    private final Path directory, snapshot, lock;
    private final PublicKey key;
    private final long floor;
    private final FaultHook hook;

    // Package-private test seam, never controlled by received catalog data.
    interface FaultHook { void run(boolean committed) throws IOException; }

    public CatalogCache(Path directory, PublicKey key, long floor) throws IOException {
        this(directory, key, floor, committed -> {});
    }

    CatalogCache(Path directory, PublicKey key, long floor, FaultHook hook) throws IOException {
        if (floor <= 0) throw new IllegalArgumentException("Invalid trust floor");
        this.directory = Files.createDirectories(directory).toRealPath();
        this.snapshot = this.directory.resolve("catalog.snapshot");
        this.lock = this.directory.resolve("catalog.lock");
        this.key = Objects.requireNonNull(key);
        this.floor = floor;
        this.hook = Objects.requireNonNull(hook);
    }

    /** A failed post-rename sync cannot be reported as a guaranteed rollback. */
    public static final class CommitUncertainException extends IOException {
        CommitUncertainException(IOException cause) {
            super("Catalog replacement occurred; reopen and verify before retrying", cause);
        }
    }

    public CatalogTrust.Verified load() throws IOException {
        synchronized (CatalogCache.class) {
            try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = channel.lock()) {
                return read();
            }
        }
    }

    public CatalogTrust.Verified install(byte[] manifest, byte[] signature, byte[] index) throws IOException {
        if (manifest == null || manifest.length != CatalogTrust.MANIFEST_BYTES ||
                signature == null || signature.length != CatalogTrust.SIGNATURE_BYTES ||
                index == null || index.length == 0 || index.length > CatalogJson.MAX_INDEX_BYTES)
            throw new IllegalArgumentException("Invalid snapshot size");
        byte[] m = manifest.clone(), s = signature.clone(), i = index.clone();
        synchronized (CatalogCache.class) {
            try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = channel.lock()) {
                CatalogTrust.Verified old = read();
                CatalogTrust.Verified next = CatalogTrust.verify(key, floor, old == null ? null : old.state, m,s,i);
                if (old != null && old.state.generation == next.state.generation) return old;
                Path tmp = Files.createTempFile(directory,"catalog-", ".pending");
                boolean committed = false;
                try {
                    try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                        write(out,m); write(out,s); write(out,i);
                        out.force(true);
                    }
                    hook.run(false);
                    Files.move(tmp,snapshot,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    committed = true;
                    try {
                        hook.run(true);
                        try (FileChannel dir = FileChannel.open(directory, StandardOpenOption.READ)) {
                            dir.force(true);
                        }
                    } catch (IOException e) { throw new CommitUncertainException(e); }
                    return next;
                } finally {
                    if (!committed) Files.deleteIfExists(tmp);
                }
            }
        }
    }

    private CatalogTrust.Verified read() throws IOException {
        FileChannel in;
        try { in = FileChannel.open(snapshot, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException e) { return null; }
        try (FileChannel channel = in) {
            long size = channel.size();
            if (size <= HEADER || size > MAX_BYTES) throw new IOException("Invalid cached snapshot size");
            byte[] m = new byte[CatalogTrust.MANIFEST_BYTES];
            byte[] s = new byte[CatalogTrust.SIGNATURE_BYTES];
            byte[] i = new byte[(int)size - HEADER];
            readFully(channel,m); readFully(channel,s); readFully(channel,i);
            if (channel.read(ByteBuffer.allocate(1)) != -1) throw new IOException("Unexpected snapshot bytes");
            return CatalogTrust.verify(key,floor,null,m,s,i);
        }
    }

    private static void readFully(FileChannel in, byte[] bytes) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        while (buf.hasRemaining()) if (in.read(buf) < 0) throw new IOException("Truncated snapshot");
    }
    private static void write(FileChannel out, byte[] bytes) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        while (buf.hasRemaining()) out.write(buf);
    }
}
