package cn.huanliu.watch;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

public final class ImportTest {
    interface Attempt{void run()throws Exception;}
    static void reject(Attempt a)throws Exception{
        try{a.run();throw new AssertionError("unsafe input accepted");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        HttpServer local=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String url="http://127.0.0.1:"+local.getAddress().getPort();
        byte[] yaml="proxies:\n  - { name: Demo, type: socks5, server: 127.0.0.1, port: 9902 }\n".getBytes(StandardCharsets.UTF_8);
        AtomicInteger calls=new AtomicInteger();
        local.createContext("/profile",x->{
            calls.incrementAndGet();
            x.sendResponseHeaders(200,yaml.length);x.getResponseBody().write(yaml);x.close();
        });
        local.createContext("/start",x->{x.getResponseHeaders().add("Location","/profile");x.sendResponseHeaders(302,-1);x.close();});
        local.createContext("/cycle",x->{x.getResponseHeaders().add("Location","/cycle");x.sendResponseHeaders(302,-1);x.close();});
        local.start();
        try{
            reject(()->Profile.download(url+"/profile",false));
            reject(()->Profile.parse(("proxy-providers:\n  unsafe: {type: http, url: '"+url+"/profile'}").getBytes(StandardCharsets.UTF_8),true));
            if(calls.get()!=0)throw new AssertionError("unapproved request");
            byte[] got=Profile.download(url+"/start",true);
            if(!Arrays.equals(yaml,got)||calls.get()!=1||Profile.parse(got,true).names.size()!=1)throw new AssertionError("redirect");
            reject(()->Profile.download(url+"/cycle",true));
            reject(()->Profile.redirect(new URL("https://example.test/a"),url));
            reject(()->Profile.redirect(new URL(url),"http://localhost:8889/"));
            reject(()->Profile.redirect(new URL(url),"http://127.0.0.1:0/"));
            reject(()->Profile.address("http://someone@example.test"));
            reject(()->Profile.address("file:///tmp/demo"));
            reject(()->Profile.address("http://example.test\\@another.invalid"));
            reject(()->Profile.read(new ByteArrayInputStream(new byte[Profile.MAX+1])));
            System.out.println("PASS confirmed HTTP, TLS-only providers, bounded redirects and input limits");
        }finally{local.stop(0);}
        ByteArrayInputStream in=new ByteArrayInputStream(new byte[Meter.LIMIT+32]);
        long clock=System.nanoTime()-1_000_000_000L;
        double value=Meter.sample(in,clock,()->true);
        if(value<=0||value>8.39||in.available()!=32)throw new AssertionError("rate calculation");
        reject(()->Meter.sample(in,clock,()->true));
        reject(()->Meter.sample(new ByteArrayInputStream(yaml),clock,()->false));
        reject(()->Meter.sample(new ByteArrayInputStream(yaml),clock-20_000_000_000L,()->true));
        System.out.println("PASS download bits per second, 1 MiB cap, interrupted and short samples");
    }
}
