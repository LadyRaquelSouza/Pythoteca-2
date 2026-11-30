package br.com.pythoteca.experimental.reader.catalog;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** A pointer locates content; only the locally anchored cache authorizes it. */
public final class CatalogDiscovery {
    static final URI POINTER = URI.create("https://raw.githubusercontent.com/LadyRaquelSouza/Pythoteca-Library/main/publications/current.txt");
    static final int POINTER_BYTES = 41;
    private final CatalogTransport.Fetcher fetcher;

    CatalogDiscovery(CatalogTransport.Fetcher fetcher) {
        this.fetcher = Objects.requireNonNull(fetcher);
    }

    static String revision(byte[] pointer) throws IOException {
        if (pointer == null || pointer.length != POINTER_BYTES || pointer[40] != 10)
            throw new IOException("Invalid publication pointer length or terminator");
        for (int i=0;i<40;i++) {
            int c=pointer[i]&255;
            if (!((c>='0' && c<='9') || (c>='a' && c<='f')))
                throw new IOException("Invalid publication revision");
        }
        return new String(pointer,0,40,StandardCharsets.US_ASCII);
    }

    public synchronized Publication refresh(CatalogCache cache) throws IOException {
        Objects.requireNonNull(cache);
        String rev = revision(fetcher.get(POINTER,POINTER_BYTES,true));
        CatalogTransport transport = new CatalogTransport(rev,fetcher);
        CatalogTrust.Verified verified = transport.refresh(cache);
        return new Publication(rev,verified,transport);
    }

    /** Reopen authenticated local metadata without network; lessons still require verified bytes. */
    public synchronized Publication loadPublication(CatalogCache cache) throws IOException {
        CatalogCache.Stored stored=Objects.requireNonNull(cache).loadStored();
        if(stored==null || stored.revision==null) return null;
        return new Publication(stored.revision,stored.catalog,new CatalogTransport(stored.revision,fetcher));
    }

    /** In-memory handle to one authenticated snapshot; never accept arbitrary lesson paths. */
    public static final class Publication {
        public final String revision;
        public final CatalogTrust.Verified catalog;
        private final CatalogTransport transport;

        private Publication(String revision, CatalogTrust.Verified catalog, CatalogTransport transport) {
            this.revision=revision;
            this.catalog=catalog;
            this.transport=transport;
        }

        /** Decode only bytes selected by this authenticated snapshot. */
        public StudyLesson studyLesson(String id) throws IOException {
            CatalogMetadata.Lesson item=metadata(id);
            return StudyLesson.decode(item,transport.lesson(item));
        }

        private CatalogMetadata.Lesson metadata(String id) throws IOException {
            for (CatalogMetadata.Lesson item : catalog.lessons)
                if (item.id.equals(id)) return item;
            throw new IOException("Lesson not present in authenticated publication");
        }

        public byte[] lesson(String id) throws IOException {
            return transport.lesson(metadata(id));
        }
    }
}
