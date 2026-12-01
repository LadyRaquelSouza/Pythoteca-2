package br.com.pythoteca.experimental.reader.catalog;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

/** A public bundle is trusted only because it comes from an authenticated APK. */
public final class CatalogTrustBundle {
    public final RSAPublicKey key;
    public final long minimumGeneration, trustEpoch;
    public final String historyHash;
    public final String registry;
    public final String environment;
    private final byte[] minimumDigest, encoded;

    private CatalogTrustBundle(RSAPublicKey key, long floor, byte[] digest, String registry, String environment, byte[] encoded, long trustEpoch, String historyHash) {
        this.key = key;
        this.minimumGeneration = floor;
        this.minimumDigest = digest.clone();
        this.registry = registry;
        this.environment = environment;
        this.encoded = encoded.clone();
        this.trustEpoch = trustEpoch;
        this.historyHash = historyHash;
    }

    byte[] encoded() { return encoded.clone(); }

    public byte[] minimumDigest() { return minimumDigest.clone(); }

    public static CatalogTrustBundle decode(byte[] bytes) {
        if (bytes == null || bytes.length > 4096) throw invalid();
        bytes = bytes.clone();
        Map<String,Object> m = CatalogJson.trustBundle(bytes);
        if (!m.keySet().equals(Set.of("schema","project","purpose","environment","channel","profile",
                "registry","fingerprint","public_der_base64","minimum_generation","minimum_manifest_sha256",
                "generation_checkpoint_sha256","trust_history_sha256","trust_epoch"))
                || !Long.valueOf(2).equals(m.get("schema"))
                || !"pythoteca".equals(m.get("project")) || !"catalog".equals(m.get("purpose"))
                || !"default".equals(m.get("channel"))
                || !"rsa3072-sha256-pkcs1-v1_5".equals(m.get("profile"))
                || !("test".equals(m.get("environment")) || "development".equals(m.get("environment"))))
            throw invalid();
        long floor = (Long)m.get("minimum_generation");
        long epoch = (Long)m.get("trust_epoch");
        if (floor <= 0 || epoch < 1 || epoch > 1024) throw invalid();
        for (String field : new String[]{"registry","fingerprint","minimum_manifest_sha256",
                "generation_checkpoint_sha256","trust_history_sha256"}) hex((String)m.get(field));
        String encoded = (String)m.get("public_der_base64");
        byte[] der = Base64.getDecoder().decode(encoded);
        if (der.length == 0 || der.length > 1024 || !Base64.getEncoder().encodeToString(der).equals(encoded))
            throw invalid();
        try {
            RSAPublicKey key = (RSAPublicKey)KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            if (!Arrays.equals(key.getEncoded(),der) || key.getModulus().bitLength()!=3072
                    || !BigInteger.valueOf(65537).equals(key.getPublicExponent())
                    || !MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(der),hex((String)m.get("fingerprint"))))
                throw invalid();
            return new CatalogTrustBundle(key,floor,hex((String)m.get("minimum_manifest_sha256")),
                    (String)m.get("registry"),(String)m.get("environment"),bytes,epoch,(String)m.get("trust_history_sha256"));
        } catch(GeneralSecurityException | ClassCastException e) { throw invalid(); }
    }

    private static byte[] hex(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) throw invalid();
        byte[] result = new byte[32];
        for(int i=0;i<result.length;i++) result[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);
        return result;
    }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid catalog trust bundle"); }
}
