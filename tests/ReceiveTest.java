package cn.huanliu.watch;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

// Use the same sender implementation as the Windows desktop app with a synthetic fixture.
public class ReceiveTest {
    public static void main(String[] args)throws Exception{
        for(boolean address:new boolean[]{false,true}){
            CountDownLatch done=new CountDownLatch(1);AtomicBoolean ok=new AtomicBoolean();
            try(Receive r=new Receive()){
                r.begin(new Receive.Listener(){
                    public void ready(String pin){
                        Thread sender=new Thread(()->{
                            try{
                                Process host=new ProcessBuilder(args[0],"loopback",address?"url":"file")
                                    .redirectError(ProcessBuilder.Redirect.INHERIT).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
                                try(java.io.OutputStream input=host.getOutputStream()){input.write((pin+"\n").getBytes(StandardCharsets.US_ASCII));}
                                if(!host.waitFor(12,TimeUnit.SECONDS)||host.exitValue()!=0)throw new AssertionError("sender");
                            }catch(Exception error){throw new RuntimeException(error);}
                        });
                        sender.start();
                    }
                    public void loaded(byte[] buf,boolean isUrl){
                        String s=new String(buf,StandardCharsets.UTF_8);
                        ok.set(isUrl==address&&s.equals(address?"https://example.invalid/profile":"proxies: []"));done.countDown();
                    }
                    public void ended(String reason){done.countDown();}
                });
                Smoke.require(done.await(16,TimeUnit.SECONDS)&&ok.get(),"receiver validates code before "+(address?"URL":"file")+" transfer");
            }
            Thread.sleep(180);
        }
    }
}
