package cn.huanliu.watch;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** One-use, short-lived receiver, bound strictly to the watch loopback for adb forward. */
final class Receive implements Closeable {
    static final int PORT=18439;
    private volatile ServerSocket server;
    private volatile Socket pending;
    private volatile boolean closed;
    private final SecureRandom rng=new SecureRandom();
    final String pin=String.format(Locale.US,"%06d",rng.nextInt(1000000));
    private byte[] mac(int purpose,byte[] first,byte[] second,byte[] data)throws IOException{
        try{
            Mac m=Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(pin.getBytes(StandardCharsets.US_ASCII),"HmacSHA256"));
            m.update((byte)purpose);m.update(first);m.update(second);
            return m.doFinal(data);
        }catch(GeneralSecurityException e){throw new IOException("MAC unavailable");}
    }
    interface Listener {
        void ready(String pin);
        void loaded(byte[] input,boolean url);
        void ended(String error);
    }
    void begin(Listener cb){
        Thread t=new Thread(()->{
            try(ServerSocket srv=new ServerSocket()){
                server=srv;if(closed)return;
                srv.setReuseAddress(true);
                srv.bind(new InetSocketAddress("127.0.0.1",PORT),2);srv.setSoTimeout(1000);
                cb.ready(pin);
                long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(150);
                int tries=0;
                while(!closed&&System.nanoTime()<end&&tries<5){
                    Socket client;
                    try{client=srv.accept();}catch(SocketTimeoutException e){continue;}
                    tries++;
                    try(Socket peer=client){
                        pending=peer;peer.setSoTimeout(6000);
                        DataInputStream in=new DataInputStream(new BufferedInputStream(peer.getInputStream()));
                        OutputStream out=peer.getOutputStream();
                        // Confirm the receiver knows the on-screen code before sending any profile.
                        if(in.readInt()!=0x484c3131)continue;
                        byte[] first=new byte[16],second=new byte[16];
                        in.readFully(first);rng.nextBytes(second);
                        out.write(second);out.write(mac(1,first,second,new byte[0]));out.flush();
                        int type=in.readUnsignedByte(),n=in.readInt();
                        if(type>1||n<=0||n>Profile.MAX||(type==1&&n>8192))continue;
                        byte[] signature=new byte[32];in.readFully(signature);
                        byte[] buf=new byte[n];in.readFully(buf);
                        if(!MessageDigest.isEqual(signature,mac(2+type,first,second,buf))||
                                closed||System.nanoTime()>=end){Arrays.fill(buf,(byte)0);continue;}
                        out.write(2);out.flush();
                        cb.loaded(buf,type==1);
                        return;
                    }catch(IOException ignored){}finally{pending=null;}
                }
                if(!closed)cb.ended(tries>=5?"尝试次数过多，请重新接收":"接收已超时，请重试");
            }catch(IOException e){if(!closed)cb.ended("接收端口暂不可用");}
        },"one-use-receiver");
        t.setDaemon(true);t.start();
    }
    @Override public void close(){
        closed=true;
        try{if(server!=null)server.close();}catch(Exception ignored){}
        try{if(pending!=null)pending.close();}catch(Exception ignored){}
    }
}
