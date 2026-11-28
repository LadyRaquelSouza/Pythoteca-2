package br.com.pythoteca.experimental.reader.catalog;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

/** Pure verification. Caller must provision trust and atomically persist accepted state. */
public final class CatalogTrust {
    private static final byte[] MAGIC = "PYTHCAT1".getBytes(StandardCharsets.US_ASCII);
    public static final int MANIFEST_BYTES = 96;
    public static final int SIGNATURE_BYTES = 384;

    private CatalogTrust() {}

    public static final class State {
        public final long generation;
        private final byte[] digest;

        public State(long generation, byte[] digest) {
            if (generation <= 0 || digest == null || digest.length != 32) throw invalid();
            this.generation = generation;
            this.digest = digest.clone();
        }

        public byte[] digest() { return digest.clone(); }
    }

    public static final class Verified {
        public final State state;
        public final List<CatalogMetadata.Lesson> lessons;
        private Verified(State state, List<CatalogMetadata.Lesson> lessons) {
            this.state = state;
            this.lessons = lessons;
        }
    }

    public static Verified verify(PublicKey trustedKey, long minimumGeneration, State previous,
                                  byte[] manifest, byte[] signature, byte[] legacy, byte[] current) {
        if (!(trustedKey instanceof RSAPublicKey) || minimumGeneration <= 0 ||
                manifest == null || manifest.length != MANIFEST_BYTES ||
                signature == null || signature.length != SIGNATURE_BYTES ||
                !validIndex(legacy) || !validIndex(current)) throw invalid();
        RSAPublicKey rsa = (RSAPublicKey) trustedKey;
        if (rsa.getModulus().bitLength() != 3072 ||
                !BigInteger.valueOf(65537).equals(rsa.getPublicExponent())) throw invalid();
        // Copy before checking to prevent mutation between verification and decoding.
        byte[] m = manifest.clone(), sig = signature.clone();
        byte[] a = legacy.clone(), b = current.clone();
        try {
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(rsa);
            verifier.update(m);
            if (!verifier.verify(sig)) throw invalid();
            ByteBuffer input = ByteBuffer.wrap(m);
            byte[] magic = new byte[8]; input.get(magic);
            if (!Arrays.equals(MAGIC, magic)) throw invalid();
            long generation = input.getLong();
            int aSize = input.getInt();
            byte[] aHash = new byte[32]; input.get(aHash);
            int bSize = input.getInt();
            byte[] bHash = new byte[32]; input.get(bHash);
            if (input.getLong() != 0 || generation < minimumGeneration ||
                    aSize != a.length || bSize != b.length) throw invalid();
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha.digest(m);
            if (previous != null && (generation < previous.generation ||
                    (generation == previous.generation && !MessageDigest.isEqual(digest, previous.digest))))
                throw invalid();
            if (!MessageDigest.isEqual(aHash, sha.digest(a)) ||
                    !MessageDigest.isEqual(bHash, sha.digest(b))) throw invalid();
            return new Verified(new State(generation, digest), CatalogJson.decode(a,b));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Catalog trust verification failed", e);
        }
    }

    private static boolean validIndex(byte[] data) {
        return data != null && data.length > 0 && data.length <= CatalogJson.MAX_INDEX_BYTES;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid signed catalog");
    }
}
