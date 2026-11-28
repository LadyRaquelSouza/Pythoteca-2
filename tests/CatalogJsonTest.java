import br.com.pythoteca.experimental.reader.catalog.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class CatalogJsonTest {
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static final String EMPTY = "{\"schema_version\":1,\"lessons\":[]}";
    static final String CURRENT = "{\"schema_version\":2,\"lessons\":[]}";
    static void reject(byte[] a, byte[] b) {
        try { CatalogJson.decode(a,b); } catch(IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid index accepted");
    }
    static void check(boolean b) { if(!b) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        check(CatalogJson.decode(bytes(EMPTY),bytes(CURRENT)).isEmpty());
        for(String s : List.of(
            "{\"schema_version\":1,\"schema_version\":1,\"lessons\":[]}",
            "{\"schema_version\":1,\"\\u0073chema_version\":1,\"lessons\":[]}",
            "{\"schema_version\":\"1\",\"lessons\":[]}",
            "{\"schema_version\":1.0,\"lessons\":[]}",
            "{\"schema_version\":1e0,\"lessons\":[]}",
            "{\"schema_version\":01,\"lessons\":[]}",
            "{\"schema_version\":+1,\"lessons\":[]}",
            "{\"schema_version\":9223372036854775808,\"lessons\":[]}",
            "{\"schema_version\":1,\"lessons\":[],}",
            "{\"schema_version\":1,\"lessons\":[{},]}",
            "{\"schema_version\":1,\"lessons\":[{\"title\":\"x\",\"title\":\"y\"}]}",
            "{\"schema_version\":1,\"lessons\":[{\"title\":\"\\uD800\"}]}",
            "{\"schema_version\":1,\"lessons\":[{\"title\":\"\\uＦＦＦＦ\"}]}",
            "{\"schema_version\":1,\"lessons\":[{\"title\":null}]}",
            "{\"schema_version\":1,\"lessons\":[[[[]]]]}",
            EMPTY+" {}", EMPTY.substring(0,EMPTY.length()-1),
            "\uFEFF"+EMPTY, "\u00a0"+EMPTY))
            reject(bytes(s),bytes(CURRENT));
        reject(new byte[]{(byte)0xc3,0x28},bytes(CURRENT));
        reject(new byte[CatalogJson.MAX_INDEX_BYTES+1],bytes(CURRENT));
        String entry="{\"id\":\"aula01\",\"title\":\"Ação \\uD83D\\uDC0D\",\"subtitle\":\"\",\"sha256\":\""+"0".repeat(64)+"\",\"bytes\":1}";
        String good="{\"schema_version\":1,\"lessons\":["+entry+"]}";
        check(CatalogJson.decode(bytes(good),bytes(CURRENT)).get(0).title.equals("Ação 🐍"));
        reject(bytes(good.replace("\"bytes\":1","\"bytes\":1,\"bytes\":1")),bytes(CURRENT));
        reject(bytes(good.replace("\"bytes\":1","\"bytes\":true")),bytes(CURRENT));
        reject(bytes(good.replace("Ação \\uD83D\\uDC0D","x".repeat(241))),bytes(CURRENT));
        System.out.println("CATALOG_JSON_OK");
        if(args.length==1) {
            Path root=Path.of(args[0]);
            var lessons=CatalogJson.decode(Files.readAllBytes(root.resolve("catalog/index.json")),Files.readAllBytes(root.resolve("modules/index.json")));
            check(lessons.size()==47);
            for(var lesson:lessons) {
                Path path=root.resolve(lesson.path);
                check(Files.size(path)==lesson.bytes);
                check(lesson.matches(Files.readAllBytes(path)));
            }
            System.out.println("CATALOG_LIBRARY_47_OK");
        }
    }
}
