package br.com.pythoteca.experimental.reader.catalog;

import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

public class CatalogTransportTest {
    interface Action { void run() throws Exception; }
    static void reject(Action a) throws Exception {
        try { a.run(); } catch (IOException | IllegalArgumentException expected) { return; }
        throw new AssertionError("Unexpected acceptance");
    }
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    static byte[] body(byte[] bytes, long declared, int limit, boolean exact) throws IOException {
        return CatalogTransport.bounded(new ByteArrayInputStream(bytes),declared,limit,exact,System.nanoTime());
    }
    public static void main(String[] args) throws Exception {
        String sha="a".repeat(40);
        CatalogTransport transport=new CatalogTransport(sha,(uri,max,exact)->{ throw new IOException("No network in policy tests"); });
        check(transport.uri("manifest.bin").toString().equals(
            "https://raw.githubusercontent.com/LadyRaquelSouza/Pythoteca-Library/"+sha+"/manifest.bin"));
        check(transport.uri("modules/aula123.json").getHost().equals("raw.githubusercontent.com"));
        for (String rev : new String[]{"main","../main","a".repeat(39),"A".repeat(40),"a".repeat(40)+"/"})
            reject(() -> new CatalogTransport(rev,(uri,max,exact)->new byte[0]));
        for (String path : new String[]{"https://example.com/","//localhost/","modules/../manifest.bin",
            "modules/aula01.json?x=1","modules/aula01.json#x","modules/aula%2f01.json",
            "catalog/aula01.json","modules/aula1.json","modules/aula123456789.json","/manifest.bin"})
            reject(() -> transport.uri(path));
        for(String ip:new String[]{"127.0.0.1","10.0.0.1","172.16.0.1","192.168.1.1","169.254.1.1",
            "100.64.0.1","0.0.0.0","224.0.0.1","192.0.2.1","198.18.0.1","203.0.113.1",
            "::1","fc00::1","fe80::1","2001:db8::1"})
            check(!CatalogTransport.publicAddress(InetAddress.getByName(ip)));
        check(CatalogTransport.publicAddress(InetAddress.getByName("185.199.108.133")));
        InetAddress allowed=InetAddress.getByName("185.199.108.133");
        InetAddress denied=InetAddress.getByName("127.0.0.1");
        java.util.List<InetAddress> original=new java.util.ArrayList<>();
        original.add(allowed);
        var checked=CatalogTransport.validatedAddresses(CatalogTransport.HOST,original);
        original.set(0,denied);
        check(checked.size()==1 && checked.get(0).equals(allowed));
        reject(() -> CatalogTransport.validatedAddresses(CatalogTransport.HOST,java.util.Arrays.asList(allowed,denied)));
        reject(() -> CatalogTransport.validatedAddresses(CatalogTransport.HOST,java.util.Collections.emptyList()));
        reject(() -> CatalogTransport.validatedAddresses("example.com",java.util.Arrays.asList(allowed)));
        check(Arrays.equals(body(new byte[]{1,2,3},3,3,true),new byte[]{1,2,3}));
        check(body(new byte[3],-1,4,false).length==3);
        reject(() -> body(new byte[4],-1,3,false));
        reject(() -> body(new byte[2],3,3,true));
        reject(() -> body(new byte[2],-1,3,true));
        reject(() -> body(new byte[3],4,3,false));
        reject(() -> body(new byte[0],-1,3,false));
        reject(() -> body(new byte[3],0,3,false));
        reject(() -> CatalogTransport.bounded(new ByteArrayInputStream(new byte[1]),1,1,true,
            System.nanoTime()-TimeUnit.SECONDS.toNanos(21)));
        Thread.currentThread().interrupt();
        try { reject(() -> body(new byte[1],1,1,true)); }
        finally { Thread.interrupted(); }
        System.out.println("CATALOG_TRANSPORT_POLICY_OK");
    }
}
