import br.com.pythoteca.experimental.reader.catalog.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class ReviewBankTest {
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static byte[] hash(byte[] b) throws Exception { return MessageDigest.getInstance("SHA-256").digest(b); }
    static void reject(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Expected rejection");
    }
    static final List<CatalogMetadata.Lesson> lessons = CatalogMetadata.validate(Map.of(
        "schema_version",2,"lessons",List.of(Map.of("id","aula101","title","Teste","subtitle","",
        "discipline","arquitetura","bytes",1,"sha256","0".repeat(64)))));
    static List<ReviewBank.Activity> decode(String json) {
        byte[] b=bytes(json);
        try { return ReviewBank.decode("lote-001",b.length,hash(b),b,lessons); }
        catch (java.security.GeneralSecurityException e) { throw new AssertionError(e); }
        catch (IllegalArgumentException e) { throw e; }
        catch (Exception e) { throw new AssertionError(e); }
    }
    public static void main(String[] args) throws Exception {
        String text = """
          {"id":"rev-0001","title":"Teste","modules":["aula101"],"disciplines":["arquitetura"],
           "primary_discipline":"arquitetura","objectives":["Teste"],"family":"teste",
           "difficulty":2,"format":"text","prompt":"Enunciado","hints":[],"solution":"Resposta",
           "explanation":"Explicação","origin":"autoral","environment":"none","estimated_minutes":3}
          """;
        String wrap = "{\"editorial_version\":1,\"batch\":\"lote-001\",\"exercises\":[%s]}";
        String json=wrap.formatted(text);
        var valid=decode(json);
        if(valid.size()!=1 || !valid.get(0).id().equals("rev-0001") || valid.get(0).answer()!=null) throw new AssertionError();
        String quiz=text.replace("\"format\":\"text\"","\"format\":\"quiz\",\"options\":[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}],\"answer\":\"a\"").replace("rev-0001","rev-0002");
        var q=decode(wrap.formatted(quiz));
        if(!q.get(0).answer().equals("a") || ReviewBank.combine(List.of(valid,q)).size()!=2) throw new AssertionError();
        reject(()->ReviewBank.combine(List.of(valid,valid)));
        reject(()->decode(wrap.formatted(text+","+text)));
        reject(()->decode(json.replace("aula101","aula999")));
        reject(()->decode(json.replace("\"disciplines\":[\"arquitetura\"]","\"disciplines\":[\"java\"]")));
        reject(()->decode(json.replace("\"format\":\"text\"","\"format\":\"code\"")));
        reject(()->decode(json.replace("\"environment\":\"none\"","\"environment\":\"python\"")));
        reject(()->decode(json.replace("\"difficulty\":2","\"difficulty\":2.0")));
        reject(()->decode(json.replace("\"difficulty\":2","\"difficulty\":2,\"difficulty\":2")));
        reject(()->decode(json.replace("lote-001","lote-002")));
        reject(()->decode(wrap.formatted(quiz.replace("\"answer\":\"a\"","\"answer\":\"z\""))));
        byte[] raw=bytes(json), digest=hash(raw);
        raw[raw.length-2]^=1;
        reject(()->ReviewBank.decode("lote-001",raw.length,digest,raw,lessons));
        reject(()->ReviewBank.decode("lote-001",raw.length+1,digest,raw,lessons));
        reject(()->ReviewBank.decode("lote-001",ReviewBank.MAX_BYTES+1,digest,raw,lessons));
        System.out.println("REVIEW_BANK_DECODER_OK");
    }
}
