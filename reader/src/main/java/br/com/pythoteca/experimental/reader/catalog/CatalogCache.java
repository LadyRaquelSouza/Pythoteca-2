package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.PublicKey;
import java.util.Arrays;
import java.util.Objects;

/** Dedicated private directory; callers must not modify its files directly. */
public final class CatalogCache {
    private static final byte[] LOCATOR_MAGIC = "PYTHLOC1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LEGACY_MAGIC = "PYTHCAT2".getBytes(StandardCharsets.US_ASCII);
    private static final int LOCATOR_BYTES = 48;
    private static final int HEADER = CatalogTrust.MANIFEST_BYTES + CatalogTrust.SIGNATURE_BYTES;
    private static final int MAX_BYTES = LOCATOR_BYTES + HEADER + CatalogJson.MAX_INDEX_BYTES;
    private final Path directory, snapshot, lock;
    private final PublicKey key;
    private final long floor;
    private final byte[] floorDigest;
    private final FaultHook hook;

    interface FaultHook { void run(boolean committed) throws IOException; }

    public CatalogCache(Path directory, PublicKey key, long floor) throws IOException {
        this(directory,key,floor,null,committed -> {});
    }

    CatalogCache(Path directory, PublicKey key, long floor, FaultHook hook) throws IOException {
        this(directory,key,floor,null,hook);
    }

    public CatalogCache(Path directory, CatalogTrustBundle bundle) throws IOException {
        this(directory,bundle.key,bundle.minimumGeneration,bundle.minimumDigest(),committed -> {});
    }

    private CatalogCache(Path directory, PublicKey key, long floor, byte[] floorDigest, FaultHook hook) throws IOException {
        if (floor <= 0) throw new IllegalArgumentException("Invalid trust floor");
        this.directory=Files.createDirectories(directory).toRealPath();
        this.snapshot=this.directory.resolve("catalog.snapshot");
        this.lock=this.directory.resolve("catalog.lock");
        this.key=Objects.requireNonNull(key);
        this.floor=floor;
        this.floorDigest=floorDigest==null?null:floorDigest.clone();
        this.hook=Objects.requireNonNull(hook);
    }

    public static final class CommitUncertainException extends IOException {
        CommitUncertainException(IOException cause) {
            super("Catalog replacement occurred; reopen and verify before retrying",cause);
        }
    }

    /** The revision is an untrusted locator, not a signed identity. */
    public static final class Stored {
        public final String revision;
        public final CatalogTrust.Verified catalog;
        private Stored(String revision,CatalogTrust.Verified catalog) {
            this.revision=revision;
            this.catalog=catalog;
        }
    }

    public CatalogTrust.Verified load() throws IOException {
        Stored stored=loadStored();
        return stored==null?null:stored.catalog;
    }

    public Stored loadStored() throws IOException {
        synchronized(CatalogCache.class) {
            try(FileChannel channel=FileChannel.open(lock,StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                FileLock ignored=channel.lock()) {
                return read();
            }
        }
    }

    public CatalogTrust.Verified install(byte[] manifest,byte[] signature,byte[] index) throws IOException {
        return install(null,manifest,signature,index).catalog;
    }

    Stored install(String revision,byte[] manifest,byte[] signature,byte[] index) throws IOException {
        if(revision!=null && !revision.matches("[0-9a-f]{40}"))
            throw new IllegalArgumentException("Invalid revision");
        if(manifest==null || manifest.length!=CatalogTrust.MANIFEST_BYTES ||
                signature==null || signature.length!=CatalogTrust.SIGNATURE_BYTES ||
                index==null || index.length==0 || index.length>CatalogJson.MAX_INDEX_BYTES)
            throw new IllegalArgumentException("Invalid snapshot size");
        byte[] m=manifest.clone(),s=signature.clone(),i=index.clone();
        synchronized(CatalogCache.class) {
            try(FileChannel channel=FileChannel.open(lock,StandardOpenOption.CREATE,StandardOpenOption.WRITE);
                FileLock ignored=channel.lock()) {
                Stored old=read();
                CatalogTrust.Verified next=verify(old==null?null:old.catalog.state,m,s,i);
                if(old!=null && old.catalog.state.generation==next.state.generation &&
                        (revision==null || Objects.equals(revision,old.revision))) return old;
                Path tmp=Files.createTempFile(directory,"catalog-",".pending");
                boolean committed=false;
                try {
                    try(FileChannel out=FileChannel.open(tmp,StandardOpenOption.WRITE)) {
                        if(revision!=null) {
                            write(out,LOCATOR_MAGIC);
                            write(out,revision.getBytes(StandardCharsets.US_ASCII));
                        }
                        write(out,m); write(out,s); write(out,i);
                        out.force(true);
                    }
                    hook.run(false);
                    Files.move(tmp,snapshot,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    committed=true;
                    try {
                        hook.run(true);
                        try(FileChannel dir=FileChannel.open(directory,StandardOpenOption.READ)) {
                            dir.force(true);
                        }
                    } catch(IOException e) { throw new CommitUncertainException(e); }
                    return new Stored(revision,next);
                } finally {
                    if(!committed) Files.deleteIfExists(tmp);
                }
            }
        }
    }

    private Stored read() throws IOException {
        FileChannel in;
        try { in=FileChannel.open(snapshot,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS); }
        catch(NoSuchFileException e) { return null; }
        try(FileChannel channel=in) {
            long size=channel.size();
            if(size<=HEADER || size>MAX_BYTES) throw new IOException("Invalid cached snapshot size");
            byte[] magic=new byte[8]; readFully(channel,magic);
            String revision=null;
            if(Arrays.equals(magic,LOCATOR_MAGIC)) {
                byte[] sha=new byte[40]; readFully(channel,sha);
                revision=new String(sha,StandardCharsets.US_ASCII);
                if(!revision.matches("[0-9a-f]{40}")) throw new IOException("Invalid cached revision");
                size-=LOCATOR_BYTES;
            } else if(Arrays.equals(magic,LEGACY_MAGIC)) {
                channel.position(0);
            } else throw new IOException("Unknown cache format");
            if(size<=HEADER || size>HEADER+CatalogJson.MAX_INDEX_BYTES)
                throw new IOException("Invalid cached payload size");
            byte[] m=new byte[CatalogTrust.MANIFEST_BYTES];
            byte[] s=new byte[CatalogTrust.SIGNATURE_BYTES];
            byte[] i=new byte[(int)size-HEADER];
            readFully(channel,m); readFully(channel,s); readFully(channel,i);
            if(channel.read(ByteBuffer.allocate(1))!=-1) throw new IOException("Unexpected snapshot bytes");
            return new Stored(revision,verify(null,m,s,i));
        }
    }

    private CatalogTrust.Verified verify(CatalogTrust.State previous,byte[] m,byte[] s,byte[] i) {
        CatalogTrust.Verified result=CatalogTrust.verify(key,floor,previous,m,s,i);
        if(floorDigest!=null && result.state.generation==floor &&
                !java.security.MessageDigest.isEqual(floorDigest,result.state.digest()))
            throw new IllegalArgumentException("Catalog differs from provisioned floor");
        return result;
    }

    private static void readFully(FileChannel in,byte[] bytes) throws IOException {
        ByteBuffer buf=ByteBuffer.wrap(bytes);
        while(buf.hasRemaining()) if(in.read(buf)<0) throw new IOException("Truncated snapshot");
    }
    private static void write(FileChannel out,byte[] bytes) throws IOException {
        ByteBuffer buf=ByteBuffer.wrap(bytes);
        while(buf.hasRemaining()) out.write(buf);
    }
}
