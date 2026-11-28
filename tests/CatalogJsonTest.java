import br.com.pythoteca.experimental.reader.catalog.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class CatalogJsonTest {
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static final String EMPTY = "{\"schema_version\":1,\"lessons\":[]}";
    static final String CURRENT = "{\"schema_version\":2,\"lessons\":[]}";
    static void reject(byte[] a) {
        try { CatalogJson.decode(a); } catch(IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid index accepted");
    }
    static void check(boolean b) { if(!b) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        check(CatalogJson.decode(bytes(CURRENT)).isEmpty());
        reject(bytes(EMPTY));
        for(String s : List.of(
            "{\"schema_version\":2,\"schema_version\":2,\"lessons\":[]}",
            "{\"schema_version\":2,\"\\u0073chema_version\":1,\"lessons\":[]}",
            "{\"schema_version\":\"2\",\"lessons\":[]}",
            "{\"schema_version\":2.0,\"lessons\":[]}",
            "{\"schema_version\":2e0,\"lessons\":[]}",
            "{\"schema_version\":02,\"lessons\":[]}",
            "{\"schema_version\":+2,\"lessons\":[]}",
            "{\"schema_version\":9223372036854575808,\"lessons\":[]}",
            "{\"schema_version\":2,\"lessons\":[],}",
            "{\"schema_version\":2,\"lessons\":[{},]}",
            "{\"schema_version\":2,\"lessons\":[{\"title\":\"x\",\"title\":\"y\"}]}",
            "{\"schema_version\":2,\"lessons\":[{\"title\":\"\\uD800\"}]}",
            "{\"schema_version\":2,\"lessons\":[{\"title\":\"\\uＦＦＦＦ\"}]}",
            "{\"schema_version\":2,\"lessons\":[{\"title\":null}]}",
            "{\"schema_version\":2,\"lessons\":[[[[]]]]}",
            CURRENT+" {}", CURRENT.substring(0,CURRENT.length()-1),
            "\uFEFF"+CURRENT, "\u00a0"+CURRENT))
            reject(bytes(s));
        reject(new byte[]{(byte)0xc3,0x28});
        reject(new byte[CatalogJson.MAX_INDEX_BYTES+1]);
        String entry="{\"id\":\"aula701\",\"discipline\":\"python\",\"title\":\"Ação \\uD83D\\uDC0D\",\"subtitle\":\"\",\"sha256\":\""+"0".repeat(64)+"\",\"bytes\":1}";
        String good="{\"schema_version\":2,\"lessons\":["+entry+"]}";
        check(CatalogJson.decode(bytes(good)).get(0).title.equals("Ação 🐍"));
        reject(bytes(good.replace("\"bytes\":1","\"bytes\":1,\"bytes\":1")));
        reject(bytes(good.replace("\"bytes\":1","\"bytes\":true")));
        reject(bytes(good.replace("Ação \\uD83D\\uDC0D","x".repeat(241))));
        System.out.println("CATALOG_JSON_OK");
        if(args.length==1) {
            Path root=Path.of(args[0]);
            var lessons=CatalogJson.decode(Files.readAllBytes(root.resolve("modules/index.json")));
            check(lessons.size()==45);
            for(var lesson:lessons) {
                Path path=root.resolve(lesson.path);
                check(Files.size(path)==lesson.bytes);
                check(lesson.matches(Files.readAllBytes(path)));
            }
            System.out.println("CATALOG_LIBRARY_45_OK");
        }
    }
}
