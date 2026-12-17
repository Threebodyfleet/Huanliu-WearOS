package cn.huanliu.watch;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** A single unmodified native core. Config travels on stdin, never on the command line. */
public final class Core implements Closeable {
    public final int port,api;
    private final File binary,home;
    private final String key=UUID.randomUUID().toString()+UUID.randomUUID();
    private volatile Process task;
    private volatile boolean closed;
    private volatile String reason="内核未启动，请检查节点配置";
    public Core(File bin,File dir,int port) throws IOException{
        binary=bin;home=dir;this.port=port;api=freePort();
    }
    static int freePort() throws IOException{
        try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){return s.getLocalPort();}
    }
    static void checkPort(int port) throws IOException {
        try(ServerSocket s=new ServerSocket()){
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress("127.0.0.1",port));
        }catch(IOException e){throw new Profile.Problem("本地端口被占用，请停止其他代理");}
    }
    static void pause(long ms) throws InterruptedIOException{
        try { Thread.sleep(ms); }catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
    }
    public boolean alive(){Process p=task;return p!=null&&p.isAlive()&&!closed;}
    public void launch(Profile data,int index,boolean rules,List<String> dns,boolean test) throws IOException{
        byte[] cfg=data.render(index,rules,port,api,key,dns);
        if(!test)checkPort(port);
        List<String> cmd=new ArrayList<>(Arrays.asList(binary.getAbsolutePath(),"-d",home.getAbsolutePath(),"-f","-"));
        if(test)cmd.add("-t");
        ProcessBuilder pb=new ProcessBuilder(cmd).directory(home).redirectErrorStream(true);
        pb.environment().put("HOME",home.getAbsolutePath());
        pb.environment().put("GOMEMLIMIT","56MiB");
        pb.environment().put("GOMAXPROCS","2");
        pb.environment().put("GOGC","55");
        try{
            synchronized(this){
                if(closed)throw new InterruptedIOException();
                try{task=pb.start();}
                catch(IOException ex){throw new Profile.Problem("系统未能执行内核，请检查安装包架构");}
            }
            final Process p=task;
            Thread drain=new Thread(()->{
                try(BufferedReader lines=new BufferedReader(new InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8))){
                    String s;
                    while((s=lines.readLine())!=null){
                        String l=s.toLowerCase(Locale.ROOT);
                        if(l.contains("bind:"))reason="本地端口被占用";
                        else if(l.contains("geosite")||l.contains("geoip"))reason="规则数据不匹配，请用手动模式";
                        else if(l.contains("proxy ")||l.contains("proxies["))reason="节点参数不完整或不受支持";
                        else if(l.contains("rules[")||l.contains("proxy group"))reason="分流规则不兼容，请用手动模式";
                    }
                }catch(IOException ignored){}
            },"core-output");
            drain.setDaemon(true);drain.start();
            try(OutputStream pipe=p.getOutputStream()){pipe.write(cfg);}
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(test?20:23);
            while(System.nanoTime()<until&&!closed){
                if(!p.isAlive()){
                    if(test&&p.exitValue()==0)return;
                    throw new Profile.Problem(reason);
                }
                if(!test){
                    try {
                        String version=call("GET","/version",null);
                        if(version.contains("\"version\"")&&socksHello(port)&&alive())return;
                    }catch(IOException waitForBind){}
                }
                pause(120);
            }
            throw new Profile.Problem(closed?"已停止":"内核启动超时");
        }catch(IOException|RuntimeException e){close();throw e;}
        finally{Arrays.fill(cfg,(byte)0);if(test)close();}
    }
    public static boolean socksHello(int port)throws IOException{
        try(Socket s=new Socket(Proxy.NO_PROXY)){
            s.connect(new InetSocketAddress("127.0.0.1",port),600);
            s.setSoTimeout(900);
            s.getOutputStream().write(new byte[]{5,1,0});
            return s.getInputStream().read()==5&&s.getInputStream().read()==0;
        }
    }
    public String call(String method,String path,String body)throws IOException{
        return call(method,path,body,2300);
    }
    private String call(String method,String path,String body,int timeout)throws IOException{
        if(!alive())throw new IOException("offline");
        HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:"+api+path).openConnection(Proxy.NO_PROXY);
        try {
            c.setConnectTimeout(1000);c.setReadTimeout(timeout);c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Authorization","Bearer "+key);
            c.setRequestMethod(method);
            if(body!=null){
                c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                byte[] b=body.getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(b.length);
                try(OutputStream out=c.getOutputStream()){out.write(b);}
            }
            int rc=c.getResponseCode();
            if(rc<200||rc>=300)throw new IOException("api "+rc);
            if(rc==204)return "";
            return new String(Profile.read(c.getInputStream()),StandardCharsets.UTF_8);
        }finally{c.disconnect();}
    }
    private static String encode(String s)throws IOException{
        return URLEncoder.encode(s,"UTF-8").replace("+","%20");
    }
    String latency(String node,String target)throws IOException{
        return call("GET","/proxies/"+encode(node)+"/delay?timeout=4500&url="+encode(target),null,5800);
    }
    // A non-forced update replaces the proxy graph in memory and keeps listeners bound.
    void reload(Profile data,int index,boolean rules,List<String> dns,
                java.util.function.Function<String,String> quote)throws IOException{
        byte[] raw=data.render(index,rules,port,api,key,dns);
        try {
            String payload=quote.apply(new String(raw,StandardCharsets.UTF_8));
            call("PUT","/configs?force=false","{\"payload\":"+payload+"}",12000);
            if(!alive()||!socksHello(port))throw new IOException("listener");
            call("DELETE","/connections",null);
        }finally{Arrays.fill(raw,(byte)0);}
    }
    public void select(String group,String json)throws IOException{
        String path="/proxies/"+URLEncoder.encode(group,"UTF-8").replace("+","%20");
        call("PUT",path,json);
        try{call("DELETE","/connections",null);}catch(IOException ignored){}
    }
    public int waitExit()throws InterruptedException{return task.waitFor();}
    @Override public synchronized void close(){
        closed=true;
        Process p=task;
        if(p!=null&&p.isAlive()){
            p.destroy();
            Thread reaper=new Thread(()->{
                try{if(!p.waitFor(1800,TimeUnit.MILLISECONDS))p.destroyForcibly();}
                catch(InterruptedException e){Thread.currentThread().interrupt();}
            },"core-stop");
            reaper.setDaemon(true);reaper.start();
        }
    }
}
