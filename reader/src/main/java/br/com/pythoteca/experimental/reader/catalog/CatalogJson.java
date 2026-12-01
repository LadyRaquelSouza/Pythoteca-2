package br.com.pythoteca.experimental.reader.catalog;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Narrow decoder for the multidisciplinary index schema, not a general lesson parser. */
public final class CatalogJson {
    public static final int MAX_INDEX_BYTES = 8 * 1024 * 1024;
    private final String source;
    private int pos;
    private CatalogJson(String source) { this.source = source; }

    public static List<CatalogMetadata.Lesson> decode(byte[] current) {
        return CatalogMetadata.validate(parse(current));
    }

    static Map<String,Object> trustBundle(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > 4096)
            throw new IllegalArgumentException("Invalid trust bundle size");
        for (byte b : bytes) if (b < 0) throw new IllegalArgumentException("Non-ASCII trust bundle");
        CatalogJson p = new CatalogJson(new String(bytes, StandardCharsets.US_ASCII));
        Map<String,Object> result = new LinkedHashMap<>();
        p.require('{');
        if (!p.take('}')) {
            do {
                String key = p.string(40);
                p.require(':');
                if (result.containsKey(key)) throw p.invalid();
                switch (key) {
                    case "schema": case "minimum_generation": case "trust_epoch": result.put(key,p.integer()); break;
                    case "public_der_base64": result.put(key,p.string(1400)); break;
                    case "project": case "purpose": case "environment": case "channel":
                    case "profile": case "registry": case "fingerprint":
                    case "minimum_manifest_sha256": case "generation_checkpoint_sha256":
                    case "trust_history_sha256": result.put(key,p.string(64)); break;
                    default: throw p.invalid();
                }
            } while (p.take(','));
            p.require('}');
        }
        p.space();
        if (p.pos != p.source.length()) throw p.invalid();
        return result;
    }

    private static Map<String,Object> parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_INDEX_BYTES)
            throw new IllegalArgumentException("Invalid index size");
        try {
            String s = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
            CatalogJson p = new CatalogJson(s);
            Map<String,Object> result = p.index();
            p.space();
            if (p.pos != s.length()) throw p.invalid();
            return result;
        } catch (CharacterCodingException e) { throw new IllegalArgumentException("Invalid UTF-8", e); }
    }
    private Map<String,Object> index() {
        Map<String,Object> result = new LinkedHashMap<>();
        require('{');
        if (take('}')) return result;
        do {
            String key = string(32);
            require(':');
            if (result.containsKey(key)) throw invalid();
            switch (key) {
                case "schema_version": result.put(key, integer()); break;
                case "lessons": result.put(key, lessons()); break;
                default: throw invalid();
            }
        } while (take(','));
        require('}');
        return result;
    }
    private List<Map<String,Object>> lessons() {
        List<Map<String,Object>> result = new ArrayList<>();
        require('[');
        if (take(']')) return result;
        do {
            if (result.size() >= CatalogMetadata.MAX_LESSONS) throw invalid();
            result.add(lesson());
        } while (take(','));
        require(']');
        return result;
    }
    private Map<String,Object> lesson() {
        Map<String,Object> result = new LinkedHashMap<>();
        require('{');
        if (take('}')) return result;
        do {
            String key = string(32);
            require(':');
            if (result.containsKey(key)) throw invalid();
            switch (key) {
                case "bytes": result.put(key, integer()); break;
                case "id": result.put(key, string(12)); break;
                case "title": result.put(key, string(CatalogMetadata.MAX_TITLE)); break;
                case "subtitle": result.put(key, string(CatalogMetadata.MAX_SUBTITLE)); break;
                case "sha256": case "discipline": result.put(key, string(64)); break;
                default: throw invalid();
            }
        } while (take(','));
        require('}');
        return result;
    }
    private long integer() {
        space();
        int start = pos;
        if (pos < source.length() && source.charAt(pos) == '-') pos++;
        if (pos >= source.length()) throw invalid();
        if (source.charAt(pos) == '0') pos++;
        else {
            if (source.charAt(pos) < '1' || source.charAt(pos) > '9') throw invalid();
            while (pos < source.length() && source.charAt(pos) >= '0' && source.charAt(pos) <= '9') {
                pos++;
                if (pos - start > 20) throw invalid();
            }
        }
        try { return Long.parseLong(source.substring(start,pos)); }
        catch (NumberFormatException e) { throw invalid(); }
    }
    private String string(int max) {
        require('"');
        StringBuilder out = new StringBuilder();
        while (pos < source.length()) {
            char c = source.charAt(pos++);
            if (c == '"') {
                for (int i=0;i<out.length();i++) {
                    char ch=out.charAt(i);
                    if (Character.isHighSurrogate(ch)) {
                        if (++i>=out.length() || !Character.isLowSurrogate(out.charAt(i))) throw invalid();
                    } else if (Character.isLowSurrogate(ch)) throw invalid();
                }
                return out.toString();
            }
            if (c < 32) throw invalid();
            if (c == '\\') {
                if (pos >= source.length()) throw invalid();
                switch (source.charAt(pos++)) {
                    case '"': c='"'; break;
                    case '\\': c='\\'; break;
                    case '/': c='/'; break;
                    case 'b': c='\b'; break;
                    case 'f': c='\f'; break;
                    case 'n': c='\n'; break;
                    case 'r': c='\r'; break;
                    case 't': c='\t'; break;
                    case 'u':
                        if (source.length()-pos < 4) throw invalid();
                        int n=0;
                        for(int i=0;i<4;i++) {
                            char h=source.charAt(pos++);
                            int digit=h>='0'&&h<='9'?h-'0':h>='a'&&h<='f'?h-'a'+10:h>='A'&&h<='F'?h-'A'+10:-1;
                            if(digit<0) throw invalid();
                            n=n*16+digit;
                        }
                        c=(char)n; break;
                    default: throw invalid();
                }
            }
            if (out.length() >= max) throw invalid();
            out.append(c);
        }
        throw invalid();
    }
    private void space() {
        while (pos < source.length()) {
            char c=source.charAt(pos);
            if(c!=' '&&c!='\t'&&c!='\n'&&c!='\r') break;
            pos++;
        }
    }
    private boolean take(char c) {
        space();
        if(pos<source.length() && source.charAt(pos)==c) { pos++; return true; }
        return false;
    }
    private void require(char c) { if(!take(c)) throw invalid(); }
    private IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid index JSON at offset "+pos); }
}
