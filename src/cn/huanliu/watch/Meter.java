package cn.huanliu.watch;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Two explicitly requested tests at most. No recurring jobs or persistent metrics. */
final class Meter {
    static final int LIMIT=1024*1024;
    static final String DOWNLOAD="https://speed.cloudflare.com/__down?bytes="+LIMIT;
    static final String[] SITES={"https://example.com/","https://www.baidu.com/"};
    private static final ThreadPoolExecutor pool=new ThreadPoolExecutor(2,2,15,TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"watch-meter");t.setDaemon(true);return t;});
    static {pool.allowCoreThreadTimeOut(true);}
    private volatile boolean cancelled;
    private volatile HttpURLConnection transfer;
    final Core core;
    Meter(Core owner){core=owner;}
    boolean active(){return !cancelled&&core.alive();}
    void submit(Runnable job){pool.execute(()->{if(active())job.run();});}
    void cancel(){
        cancelled=true;
        HttpURLConnection c=transfer;
        if(c!=null)pool.execute(c::disconnect);
    }
    double download()throws IOException{
        Proxy proxy=new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",core.port));
        HttpURLConnection c=(HttpURLConnection)new URL(DOWNLOAD).openConnection(proxy);
        transfer=c;
        try{
            if(!active())throw new IOException();
            c.setRequestProperty("Accept-Encoding","identity");
            c.setRequestProperty("Connection","close");
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5500);c.setReadTimeout(4500);
            long start=System.nanoTime();
            if(c.getResponseCode()!=200)throw new IOException();
            long length=c.getContentLengthLong();
            if(length>=0&&length!=LIMIT)throw new IOException();
            try(InputStream in=c.getInputStream()){return sample(in,start,this::active);}
        }finally{transfer=null;c.disconnect();}
    }
    static double sample(InputStream in,long start,BooleanSupplier active)throws IOException{
        byte[] buf=new byte[16384];int total=0;
        while(total<LIMIT){
            if(!active.getAsBoolean()||System.nanoTime()-start>18_000_000_000L)throw new IOException();
            int n=in.read(buf,0,Math.min(buf.length,LIMIT-total));
            if(n<=0)throw new IOException();
            total+=n;
        }
        long elapsed=System.nanoTime()-start;
        if(elapsed<=0||elapsed>18_000_000_000L||!active.getAsBoolean())throw new IOException();
        return total*8000d/elapsed;
    }
}
