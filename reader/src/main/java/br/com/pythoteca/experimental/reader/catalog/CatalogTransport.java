package br.com.pythoteca.experimental.reader.catalog;

import java.io.*;
import java.net.*;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;

/** Experimental transport, not connected to UI or enabled by Android permissions. */
public final class CatalogTransport {
    private static final String BASE = "https://raw.githubusercontent.com/LadyRaquelSouza/Pythoteca-Library/";
    static final String HOST = "raw.githubusercontent.com";
    private static final long READ_BUDGET = TimeUnit.SECONDS.toNanos(20);
    private final String revision;
    private final Fetcher fetcher;

    interface Fetcher { byte[] get(URI uri, int max, boolean exact) throws IOException; }

    CatalogTransport(String revision, Fetcher fetcher) {
        if (revision == null || !revision.matches("[0-9a-f]{40}"))
            throw new IllegalArgumentException("Expected immutable commit SHA");
        this.revision = revision;
        this.fetcher = Objects.requireNonNull(fetcher);
    }

    URI uri(String path) {
        if (path == null || !(path.equals("manifest.bin") || path.equals("manifest.sig") ||
                path.equals("modules/index.json") || path.matches("modules/aula[0-9]{2,8}\\.json")))
            throw new IllegalArgumentException("Invalid catalog path");
        return URI.create(BASE + revision + "/" + path);
    }

    public synchronized CatalogTrust.Verified refresh(CatalogCache cache) throws IOException {
        Objects.requireNonNull(cache);
        byte[] manifest = get("manifest.bin", CatalogTrust.MANIFEST_BYTES, true);
        byte[] signature = get("manifest.sig", CatalogTrust.SIGNATURE_BYTES, true);
        byte[] index = get("modules/index.json", CatalogJson.MAX_INDEX_BYTES, false);
        return cache.install(revision,manifest,signature,index).catalog;
    }

    /** Call only with lesson metadata from an authenticated catalog. */
    public synchronized byte[] lesson(CatalogMetadata.Lesson lesson) throws IOException {
        Objects.requireNonNull(lesson);
        byte[] data = get(lesson.path,lesson.bytes,true);
        if (!lesson.matches(data)) throw new IOException("Lesson integrity mismatch");
        return data;
    }

    private byte[] get(String path, int max, boolean exact) throws IOException {
        return fetcher.get(uri(path),max,exact);
    }

    static List<InetAddress> validatedAddresses(String host, List<InetAddress> resolved) throws UnknownHostException {
        if (!HOST.equals(host) || resolved == null || resolved.isEmpty())
            throw new UnknownHostException("Unexpected host or empty DNS response");
        List<InetAddress> copy = new ArrayList<>(resolved);
        for (InetAddress address : copy)
            if (address == null || !publicAddress(address)) throw new UnknownHostException("Non-public DNS response");
        return Collections.unmodifiableList(copy);
    }

    static boolean publicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() ||
                address.isLinkLocalAddress() || address.isSiteLocalAddress() ||
                address.isMulticastAddress()) return false;
        byte[] b = address.getAddress();
        if (b.length == 4) {
            int a = b[0]&255, c=b[1]&255, d=b[2]&255;
            return a != 0 && a != 127 && a < 224 &&
                !(a==100 && c>=64 && c<=127) &&
                !(a==192 && c==0 && (d==0 || d==2)) && !(a==192 && c==88 && d==99) &&
                !(a==198 && (c==18 || c==19 || (c==51 && d==100))) &&
                !(a==203 && c==0 && d==113);
        }
        // Restrict IPv6 to global-unicast space, excluding documentation range.
        return b.length==16 && (b[0]&0xe0)==0x20 &&
                !((b[0]&255)==0x20 && (b[1]&255)==2) &&
                !((b[0]&255)==0x20 && (b[1]&255)==1 && (b[2]&255)<2) &&
                !((b[0]&255)==0x20 && (b[1]&255)==1 && (b[2]&255)==0x0d && (b[3]&255)==0xb8);
    }

    static byte[] bounded(InputStream in, long declared, int max, boolean exact, long start) throws IOException {
        if (max <= 0 || max > CatalogJson.MAX_INDEX_BYTES || declared < -1 ||
                declared > max || declared==0 || (exact && declared!=-1 && declared!=max))
            throw new IOException("Invalid response length");
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(max,8192));
        byte[] buffer = new byte[8192];
        while (true) {
            if (System.nanoTime()-start > READ_BUDGET || Thread.currentThread().isInterrupted())
                throw new InterruptedIOException("Read interrupted or timed out");
            int n = in.read(buffer,0,Math.min(buffer.length,max-out.size()+1));
            if (System.nanoTime()-start > READ_BUDGET || Thread.currentThread().isInterrupted())
                throw new InterruptedIOException("Read interrupted or timed out");
            if (n < 0) break;
            if (n==0 || n>max-out.size()) throw new IOException("Invalid or excessive body");
            out.write(buffer,0,n);
        }
        int size=out.size();
        if (size==0 || (declared!=-1 && size!=declared) || (exact && size!=max))
            throw new IOException("Truncated or invalid response");
        return out.toByteArray();
    }
}
