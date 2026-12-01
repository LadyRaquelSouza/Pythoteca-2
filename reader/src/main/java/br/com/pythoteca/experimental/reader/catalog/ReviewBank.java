package br.com.pythoteca.experimental.reader.catalog;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Candidate payload decoder. The expected digest MUST come from authenticated metadata.
 * This class does not authenticate a publication or enable network retrieval.
 */
public final class ReviewBank {
    public static final int MAX_BYTES = 1024 * 1024;
    public static final int MAX_ACTIVITIES = 512;
    public record Option(String id, String text) {}
    public record Activity(String id, String title, List<String> modules, List<String> disciplines,
        String primaryDiscipline, List<String> objectives, String family, int difficulty,
        String format, String prompt, List<String> hints, String solution, String explanation,
        int estimatedMinutes, List<Option> options, String answer) {}
    private ReviewBank() {}

    public static List<Activity> decode(String expectedBatch, int expectedBytes, byte[] expectedDigest,
            byte[] bytes, List<CatalogMetadata.Lesson> lessons) {
        require(expectedBatch != null && expectedBatch.matches("lote-[0-9]{3,8}"), "batch");
        require(bytes != null && expectedBytes > 0 && expectedBytes <= MAX_BYTES &&
                bytes.length == expectedBytes && expectedDigest != null && expectedDigest.length == 32, "size");
        byte[] copy = bytes.clone();
        try {
            require(MessageDigest.isEqual(expectedDigest, MessageDigest.getInstance("SHA-256").digest(copy)), "digest");
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        Map<String,String> disciplines = new HashMap<>();
        for (CatalogMetadata.Lesson lesson : lessons) require(disciplines.put(lesson.id, lesson.discipline) == null, "catalog duplicate");
        Map<?,?> root = LessonParser.parse(copy);
        keys(root, Set.of("editorial_version","batch","exercises"));
        require(Long.valueOf(1).equals(root.get("editorial_version")) && expectedBatch.equals(root.get("batch")), "version or batch");
        List<?> rows = array(root,"exercises",1,MAX_ACTIVITIES);
        List<Activity> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Object row : rows) {
            Map<?,?> m = object(row);
            String format = string(m,"format",16);
            Set<String> fields = new HashSet<>(Set.of("id","title","modules","disciplines","primary_discipline",
                "objectives","family","difficulty","format","prompt","hints","solution","explanation",
                "origin","environment","estimated_minutes"));
            require(format.equals("quiz") || format.equals("text"), "format");
            if (format.equals("quiz")) fields.addAll(Set.of("options","answer"));
            keys(m,fields);
            String id = string(m,"id",16);
            require(id.matches("rev-[0-9]{4,12}") && ids.add(id), "ID");
            List<String> modules = strings(m,"modules",1,64,12);
            List<String> ds = strings(m,"disciplines",1,7,64);
            Set<String> derived = new HashSet<>();
            for (String module : modules) {
                require(disciplines.containsKey(module), "unknown module");
                derived.add(disciplines.get(module));
            }
            require(new HashSet<>(modules).size()==modules.size() && new HashSet<>(ds).size()==ds.size()
                && derived.equals(new HashSet<>(ds)), "discipline mismatch");
            String primary = string(m,"primary_discipline",64);
            require(derived.contains(primary), "primary");
            String family = string(m,"family",128);
            require(family.matches("[a-z0-9-]{1,128}"), "family");
            require("autoral".equals(m.get("origin")) && "none".equals(m.get("environment")), "unsupported environment");
            List<Option> options = new ArrayList<>();
            String answer = null;
            if (format.equals("quiz")) {
                Set<String> optionIds = new HashSet<>();
                for (Object raw : array(m,"options",2,16)) {
                    Map<?,?> o = object(raw);
                    keys(o,Set.of("id","text"));
                    String oid = string(o,"id",128);
                    require(oid.matches("[A-Za-z0-9_-]{1,128}") && optionIds.add(oid), "option ID");
                    options.add(new Option(oid,string(o,"text",8192)));
                }
                answer = string(m,"answer",128);
                require(optionIds.contains(answer), "answer");
            }
            result.add(new Activity(id,string(m,"title",240),modules,ds,primary,
                strings(m,"objectives",1,64,8192),family,integer(m,"difficulty",1,3),format,
                string(m,"prompt",32768),strings(m,"hints",0,32,8192),string(m,"solution",32768),
                string(m,"explanation",32768),integer(m,"estimated_minutes",1,1440),List.copyOf(options),answer));
        }
        return List.copyOf(result);
    }
    /** Reject duplicates across batches instead of silently replacing activities. */
    public static List<Activity> combine(List<List<Activity>> batches) {
        require(batches.size() <= 256, "batch count");
        List<Activity> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (List<Activity> batch : batches) for (Activity a : batch) {
            require(out.size()<20000 && ids.add(a.id()), "bank count or duplicate");
            out.add(a);
        }
        return List.copyOf(out);
    }
    private static void require(boolean ok,String reason) {
        if (!ok) throw new IllegalArgumentException("Invalid review bank: "+reason);
    }
    private static void keys(Map<?,?> m,Set<String> fields) { require(m.keySet().equals(fields),"fields"); }
    private static Map<?,?> object(Object x) { require(x instanceof Map,"object"); return (Map<?,?>)x; }
    private static List<?> array(Map<?,?> m,String k,int min,int max) {
        Object x=m.get(k); require(x instanceof List,"array");
        List<?> v=(List<?>)x; require(v.size()>=min && v.size()<=max,"array size"); return v;
    }
    private static String string(Map<?,?> m,String k,int max) { return text(m.get(k),max); }
    private static String text(Object x,int max) {
        require(x instanceof String,"text"); String s=(String)x;
        require(!s.isBlank() && s.length()<=max,"text size");
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            require(!Character.isISOControl(c) || c=='\n' || c=='\r' || c=='\t',"control character");
        }
        return s;
    }
    private static List<String> strings(Map<?,?> m,String k,int min,int max,int chars) {
        List<String> out=new ArrayList<>();
        for (Object x:array(m,k,min,max)) out.add(text(x,chars));
        return List.copyOf(out);
    }
    private static int integer(Map<?,?> m,String k,int min,int max) {
        Object x=m.get(k); require(x instanceof Long,"integer");
        long v=(Long)x; require(v>=min && v<=max,"integer range"); return (int)v;
    }
}
