package cn.huanliu.watch;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class Smoke {
    // Two local stand-ins for authenticated outbound CONNECT endpoints.
    static class Node implements AutoCloseable {
        final ServerSocket server;
        final String name;
        final AtomicInteger hits=new AtomicInteger();
        Node(String text)throws IOException{
            name=text;
            server=new ServerSocket(0,16,InetAddress.getByName("127.0.0.1"));
            Thread t=new Thread(()->{
                while(!server.isClosed()){
                    try(Socket s=server.accept()){
                        s.setSoTimeout(4000);
                        BufferedReader in=new BufferedReader(new InputStreamReader(s.getInputStream(),StandardCharsets.US_ASCII));
                        String line=in.readLine(); if(line==null)continue;
                        while(!"".equals(in.readLine())){}
                        if(!line.startsWith("CONNECT "))throw new IOException("expected CONNECT");
                        hits.incrementAndGet();
                        OutputStream w=s.getOutputStream();
                        w.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        w.flush();
                        String request=in.readLine();
                        if(request!=null&&request.startsWith("HEAD ")){
                            while(!"".equals(in.readLine())){}
                            Thread.sleep(45);
                            w.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        }else w.write((name+"\n").getBytes(StandardCharsets.US_ASCII));
                        w.flush();
                    }catch(Exception e){if(!server.isClosed())System.out.println("test endpoint: "+e);}
                }
            });
            t.setDaemon(true);t.start();
        }
        int port(){return server.getLocalPort();}
        public void close()throws IOException{server.close();}
    }
    static void require(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("PASS "+what);}
    static String quote(String s){
        return "\""+s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r")+"\"";
    }
    static String http(int port)throws IOException{
        try(Socket s=new Socket("127.0.0.1",port)){
            s.setSoTimeout(6000);
            s.getOutputStream().write("CONNECT example.test:443 HTTP/1.1\r\nHost: example.test:443\r\n\r\nping\n".getBytes(StandardCharsets.US_ASCII));
            BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream(),StandardCharsets.US_ASCII));
            String header=r.readLine();
            if(header==null||!header.contains("200"))throw new IOException("connect failed "+header);
            String l;while((l=r.readLine())!=null&&!l.isEmpty()){}
            return r.readLine();
        }
    }
    static String socks(int port)throws IOException{
        try(Socket s=new Socket("127.0.0.1",port)){
            s.setSoTimeout(6000);
            OutputStream w=s.getOutputStream();DataInputStream r=new DataInputStream(s.getInputStream());
            w.write(new byte[]{5,1,0});r.readUnsignedShort();
            w.write(new byte[]{5,1,0,3,12});w.write("example.test".getBytes(StandardCharsets.US_ASCII));w.write(new byte[]{1,(byte)187});
            if(r.readUnsignedShort()!=0x500)throw new IOException("SOCKS");
            r.read();int addr=r.read();r.skipBytes((addr==1?4:addr==4?16:r.readUnsignedByte())+2);
            w.write("ping\n".getBytes(StandardCharsets.US_ASCII));
            return new BufferedReader(new InputStreamReader(r,StandardCharsets.US_ASCII)).readLine();
        }
    }
    public static void main(String[] args)throws Exception{
        File bin=new File(args[0]);File home=new File(args[1]);home.mkdirs();
        try(Node a=new Node("alpha");Node b=new Node("beta")){
            String yaml="proxies:\n  - {name: first, type: http, server: 127.0.0.1, port: "+a.port()+"}\n"+
              "  - {name: second, type: http, server: 127.0.0.1, port: "+b.port()+"}\n"+
              "allow-lan: true\nexternal-controller: 0.0.0.0:9090\nsecret: public\nlisteners: [{type: http,port: 8999}]\n"+
              "tun: {enable: true}\nproxy-groups:\n  - {name: proxy, type: select, proxies: [second, first]}\nrules: [\"MATCH,proxy\"]\n";
            Profile p=Profile.parse(yaml.getBytes(StandardCharsets.UTF_8),false);
            p=Profile.parse(p.stored(),false);
            require(p.names.size()==2&&p.rules.size()==1,"round trip");
            String safe=new String(p.render(0,false,17890,9000,"change",Collections.emptyList()),StandardCharsets.UTF_8);
            require(!safe.contains("0.0.0.0")&&!safe.contains("8999")&&!safe.contains("public")&&!safe.contains("tun:"),"no imported listeners, TUN or public controller");
            try{Profile.parse("!unsafe anything".getBytes(),false);throw new AssertionError();}catch(IOException ok){System.out.println("PASS reject custom tags");}
            int port=Core.freePort();
            List<String> dns=Collections.singletonList("127.0.0.1");
            try(Core c=new Core(bin,home,port)){c.launch(p,0,false,dns,true);System.out.println("PASS core validation");}
            try(Core c=new Core(bin,home,port)){
                c.launch(p,0,false,dns,false);
                HttpURLConnection unauthorized=(HttpURLConnection)new URL("http://127.0.0.1:"+c.api+"/version").openConnection(Proxy.NO_PROXY);
                require(unauthorized.getResponseCode()==401,"controller requires session key");unauthorized.disconnect();
                require("alpha".equals(http(port)),"HTTP CONNECT → first");
                c.select(Profile.GROUP,"{\"name\":\"second\"}");
                require("beta".equals(socks(port)),"SOCKS5 → second after switch");
                require(a.hits.get()==1&&b.hits.get()==1,"verified by independent upstream counters");
                String stats=c.call("GET","/connections",null);
                require(stats.contains("\"uploadTotal\"")&&stats.contains("\"downloadTotal\""),"traffic API fields");
                String response=c.latency("first","http://example.test/ping");
                require(response.contains("\"delay\"")&&a.hits.get()==2&&"beta".equals(http(port)),"node delay probe keeps current route");
                String other="proxies:\n  - {name: '节点 A + B', type: http, server: 127.0.0.1, port: "+a.port()+"}\n";
                Profile alternate=Profile.parse(other.getBytes(StandardCharsets.UTF_8),false);
                c.reload(alternate,0,false,dns,Smoke::quote);
                require("alpha".equals(http(port)),"live profile switch on original mixed port");
                require(c.latency("节点 A + B","http://example.test/ping").contains("\"delay\""),"UTF-8 and escaped delay path");
                try{c.call("PUT","/configs?force=false","{\"payload\":\"[\"}");throw new AssertionError("invalid reload");}
                catch(IOException rejected){require("alpha".equals(http(port)),"invalid reload leaves active route usable");}
                c.reload(p,1,false,dns,Smoke::quote);
                require("beta".equals(socks(port)),"return to saved selection without restarting");
            }
            Thread.sleep(650);
            Core.checkPort(port);System.out.println("PASS port released after stop");
            try(Core c=new Core(bin,home,port)){
                c.launch(p,0,true,dns,false);
                require("beta".equals(http(port)),"profile rule → second");
            }
        }
    }
}
