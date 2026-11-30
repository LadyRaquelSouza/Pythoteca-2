import br.com.pythoteca.experimental.reader.catalog.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

public class CatalogStudyTest {
    static void check(boolean b) { if(!b) throw new AssertionError(); }
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static CatalogMetadata.Lesson metadata(byte[] b) throws Exception {
        StringBuilder hash=new StringBuilder();
        for(byte x:MessageDigest.getInstance("SHA-256").digest(b)) hash.append(String.format("%02x",x&255));
        return CatalogMetadata.validate(Map.of("schema_version",2,"lessons",List.of(Map.of(
            "id","aula101","title","Título","subtitle","","discipline","arquitetura",
            "bytes",b.length,"sha256",hash.toString())))).get(0);
    }
    static StudyLesson parse(String s) throws Exception {
        byte[] b=bytes(s); return StudyLesson.decode(metadata(b),b);
    }
    interface Action { void run() throws Exception; }
    static void rejects(Action a) throws Exception {
        try { a.run(); } catch(IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid lesson accepted");
    }
    public static void main(String[] args) throws Exception {
        String quiz="{\"id\":\"01\",\"group\":\"g\",\"title\":\"q\",\"prompt\":\"p\",\"hint\":\"h\",\"explanation\":\"e\",\"mode\":\"quiz\",\"starter\":\"\",\"solution\":\"s\",\"expected\":null,\"required\":false,\"options\":[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}],\"answer\":\"a\"}";
        String text=quiz.replace("\"01\"","\"02\"").replace("\"quiz\"","\"text\"").replace(",\"options\":[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}],\"answer\":\"a\"","");
        String root="{\"schema_version\":2,\"id\":\"aula101\",\"discipline\":\"arquitetura\",\"title\":\"Título\",\"subtitle\":\"\",\"objectives\":\"o\",\"source\":\"s\",\"chapters\":[{\"title\":\"c\",\"text\":\"linha\\n😀\",\"example\":\"<script>texto</script>\"}],\"exercises\":["+quiz+","+text+"]}";
        StudyLesson s=parse(root);
        check(s.chapters.get(0).text.equals("linha\n😀"));
        check(s.chapters.get(0).example.equals("<script>texto</script>"));
        check(s.exercises.size()==2 && s.exercises.get(0).answer.equals("a"));
        check(s.exercises.get(1).mode==StudyLesson.Mode.TEXT && s.exercises.get(1).answer==null);
        try { s.exercises.clear(); throw new AssertionError(); } catch(UnsupportedOperationException expected) {}
        rejects(()->parse(root.replace("\"schema_version\":2","\"schema_version\":3")));
        rejects(()->parse(root.replace("\"aula101\"","\"aula102\"")));
        rejects(()->parse(root.replace("\"Título\"","\"Outro\"")));
        rejects(()->parse(root.replace("\"answer\":\"a\"","\"answer\":\"z\"")));
        rejects(()->parse(root.replace("\"id\":\"b\"","\"id\":\"a\"")));
        rejects(()->parse(root.replace("\"02\"","\"01\"")));
        rejects(()->parse(root.replace("\"required\":false","\"required\":0")));
        rejects(()->parse(root.replace("\"expected\":null","\"expected\":\"42\"")));
        rejects(()->parse(root.replace("\"mode\":\"quiz\"","\"mode\":\"code\"")));
        rejects(()->parse(root.replace("\"source\":\"s\"","\"source\":\"s\",\"source\":\"t\"")));
        rejects(()->parse(root.replace("\"source\":\"s\"","\"source\":\"s\",\"extra\":null")));
        rejects(()->parse(root.replace("\"source\":\"s\"","\"source\":\"\\uD800\"")));
        rejects(()->parse(root+"{}"));
        byte[] b=bytes(root); CatalogMetadata.Lesson m=metadata(b); b[b.length-1]=' ';
        rejects(()->StudyLesson.decode(m,b));
        byte[] malformed=bytes(root); malformed[0]=(byte)0xff;
        rejects(()->StudyLesson.decode(metadata(malformed),malformed));
        System.out.println("STUDY_LESSON_OK");
        if(args.length>0) {
            Path dir=Path.of(args[0]);
            List<CatalogMetadata.Lesson> index=CatalogJson.decode(Files.readAllBytes(dir.resolve("modules/index.json")));
            int chapters=0, exercises=0, required=0;
            for(CatalogMetadata.Lesson item:index) {
                try {
                    StudyLesson lesson=StudyLesson.decode(item,Files.readAllBytes(dir.resolve(item.path)));
                    chapters+=lesson.chapters.size(); exercises+=lesson.exercises.size();
                    for(StudyLesson.Exercise e:lesson.exercises) if(e.required) required++;
                } catch(RuntimeException e) { throw new AssertionError(item.id,e); }
            }
            System.out.println("STUDY_LIBRARY_COUNTS chapters="+chapters+" exercises="+exercises+" required="+required);
            check(index.size()==45 && chapters==360 && exercises==1878 && required==464);
            System.out.println("STUDY_LIBRARY_45_OK chapters="+chapters+" exercises="+exercises+" required="+required);
        }
    }
}
