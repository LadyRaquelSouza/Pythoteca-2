package br.com.pythoteca.experimental.reader.catalog;

import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Strict, bounded v2 theoretical lesson decoder. No rendering or execution. */
public final class StudyLesson {
    public final String id, discipline, title, subtitle, objectives, source;
    public final List<Chapter> chapters;
    public final List<Exercise> exercises;

    private StudyLesson(Map<String,Object> m) {
        keys(m,"schema_version","id","discipline","title","subtitle","objectives","source","chapters","exercises");
        if (!Long.valueOf(2).equals(m.get("schema_version"))) throw invalid("schema");
        id=str(m,"id"); discipline=str(m,"discipline"); title=str(m,"title");
        subtitle=str(m,"subtitle"); objectives=str(m,"objectives"); source=str(m,"source");
        List<Chapter> cs=new ArrayList<>();
        for(Object x:array(m,"chapters")) cs.add(new Chapter(object(x)));
        if(cs.isEmpty()) throw invalid("empty chapters");
        chapters=Collections.unmodifiableList(cs);
        List<Exercise> es=new ArrayList<>();
        Set<String> ids=new HashSet<>();
        for(Object x:array(m,"exercises")) {
            Exercise e=new Exercise(object(x));
            if(!ids.add(e.id)) throw invalid("duplicate exercise ID");
            es.add(e);
        }
        exercises=Collections.unmodifiableList(es);
    }

    public static final class Chapter {
        public final String title,text,example;
        private Chapter(Map<String,Object> m) {
            keys(m,"title","text","example");
            title=str(m,"title"); text=str(m,"text"); example=str(m,"example");
        }
    }
    public enum Mode { QUIZ, TEXT }
    public static final class Option {
        public final String id,text;
        private Option(Map<String,Object> m) {
            keys(m,"id","text"); id=identifier(m); text=str(m,"text");
        }
    }
    public static final class Exercise {
        public final String id,group,title,prompt,hint,explanation,starter,solution,answer;
        public final Mode mode;
        public final boolean required;
        public final List<Option> options;
        private Exercise(Map<String,Object> m) {
            String kind=str(m,"mode");
            if(kind.equals("quiz")) {
                mode=Mode.QUIZ;
                keys(m,"id","group","title","prompt","hint","explanation","mode","starter","solution","expected","required","options","answer");
            } else if(kind.equals("text")) {
                mode=Mode.TEXT;
                keys(m,"id","group","title","prompt","hint","explanation","mode","starter","solution","expected","required");
            } else throw invalid("unsupported exercise mode");
            id=identifier(m); group=str(m,"group"); title=str(m,"title"); prompt=str(m,"prompt");
            hint=str(m,"hint"); explanation=str(m,"explanation"); starter=str(m,"starter"); solution=str(m,"solution");
            if(m.get("expected")!=null || !(m.get("required") instanceof Boolean)) throw invalid("exercise contract");
            required=(Boolean)m.get("required");
            List<Option> os=new ArrayList<>();
            if(mode==Mode.QUIZ) {
                Set<String> ids=new HashSet<>();
                for(Object x:array(m,"options")) {
                    Option o=new Option(object(x));
                    if(!ids.add(o.id)) throw invalid("duplicate option");
                    os.add(o);
                }
                answer=str(m,"answer");
                if(os.size()<2 || !ids.contains(answer)) throw invalid("quiz answer");
            } else answer=null;
            options=Collections.unmodifiableList(os);
        }
    }

    /** Metadata must come from an authenticated catalog; hash alone is not authentication. */
    public static StudyLesson decode(CatalogMetadata.Lesson metadata,byte[] bytes) {
        Objects.requireNonNull(metadata);
        if(bytes==null || bytes.length!=metadata.bytes || bytes.length>CatalogMetadata.MAX_LESSON_BYTES)
            throw invalid("size");
        byte[] copy=bytes.clone();
        if(!metadata.matches(copy)) throw invalid("digest");
        StudyLesson lesson=new StudyLesson(LessonParser.parse(copy));
        if(metadata.schema!=2 || !metadata.id.equals(lesson.id) || !metadata.title.equals(lesson.title)
                || !metadata.subtitle.equals(lesson.subtitle) || !metadata.discipline.equals(lesson.discipline))
            throw invalid("metadata mismatch");
        return lesson;
    }

    private static IllegalArgumentException invalid(String reason) {
        return new IllegalArgumentException("Invalid lesson: "+reason);
    }
    private static void keys(Map<String,Object> m,String... fields) {
        if(!m.keySet().equals(new HashSet<>(Arrays.asList(fields)))) throw invalid("fields");
    }
    private static String str(Map<String,Object> m,String k) {
        Object x=m.get(k);
        if(!(x instanceof String)) throw invalid(k);
        return (String)x;
    }
    private static String identifier(Map<String,Object> m) {
        String id=str(m,"id");
        if(!id.matches("[A-Za-z0-9_-]{1,128}")) throw invalid("ID");
        return id;
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> object(Object x) {
        if(!(x instanceof Map)) throw invalid("object");
        return (Map<String,Object>)x;
    }
    private static List<?> array(Map<String,Object> m,String k) {
        Object x=m.get(k);
        if(!(x instanceof List)) throw invalid(k);
        return (List<?>)x;
    }
}

/** Bounded JSON subset for this schema, with decoded duplicate-key rejection. */
final class LessonParser {
    private final String source;
    private int pos,nodes;
    private LessonParser(String source) {this.source=source;}
    static Map<String,Object> parse(byte[] bytes) {
        try {
            String s=StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
            LessonParser p=new LessonParser(s);
            Map<String,Object> m=p.object(0);
            p.space();
            if(p.pos!=s.length()) throw p.invalid();
            return m;
        } catch(CharacterCodingException e) {throw new IllegalArgumentException("Invalid lesson UTF-8",e);}
    }
    private Object value(int depth) {
        if(depth>8 || ++nodes>200000) throw invalid();
        space();
        if(pos>=source.length()) throw invalid();
        switch(source.charAt(pos)) {
            case '{': return object(depth);
            case '[':
                require('[');
                List<Object> list=new ArrayList<>();
                if(!take(']')) {
                    do {list.add(value(depth+1));} while(take(','));
                    require(']');
                }
                return list;
            case '"': return string(CatalogMetadata.MAX_LESSON_BYTES);
            case 't': literal("true"); return true;
            case 'f': literal("false"); return false;
            case 'n': literal("null"); return null;
            default: return integer();
        }
    }
    private Map<String,Object> object(int depth) {
        require('{');
        Map<String,Object> m=new LinkedHashMap<>();
        if(!take('}')) {
            do {
                String k=string(64); require(':');
                if(m.containsKey(k)) throw invalid();
                m.put(k,value(depth+1));
            } while(take(','));
            require('}');
        }
        return m;
    }
    private void literal(String s) {
        if(!source.startsWith(s,pos)) throw invalid();
        pos+=s.length();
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
    private IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid lesson JSON at offset "+pos); }
}

