package cn.huanliu.watch;

import android.app.Application;
import android.content.*;
import android.net.*;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.net.*;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

public class WatchApp extends Application {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final Handler main=new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    SystemLink link;
    Vault vault;
    volatile Profile profile;
    volatile int slot;
    volatile Relay relay;
    volatile long startedAt, stopAt;
    volatile String url="",message="";
    volatile boolean loading=true, busy=false, starting=false, stopping=false;
    volatile Core live;
    private File dir,bin;
    Runnable changed;
    @Override public void onCreate(){
        super.onCreate();
        prefs=getSharedPreferences("state",MODE_PRIVATE);
        link=new SystemLink(this);vault=new Vault(this);
        dir=new File(getNoBackupFilesDir(),"core");dir.mkdirs();
        bin=new File(getApplicationInfo().nativeLibraryDir,"libmihomo.so");
        worker.execute(()->{
            if(!link.clear())message="需要恢复系统代理，请打开系统代理页";
            slot=prefs.getInt("active",0);
            if(slot<0||slot>=Library.LIMIT||!vault.exists(slot))
                slot=Math.max(0,Library.first(vault.occupied(),true));
            if(vault.exists(slot))try{
                Vault.Saved s=vault.load(slot);profile=s.profile;url=s.url;
            }catch(Exception e){message="读取失败，请在配置库中切换或移除损坏的配置";}
            loading=false;notifyUi();
        });
    }
    void notifyUi(){main.post(()->{if(changed!=null)changed.run();});}
    int index(){
        Profile p=profile;int n=prefs.getInt(field("index"),0);
        return p!=null&&n>=0&&n<p.names.size()?n:0;
    }
    String field(String name){return Library.key(slot,name);}
    String label(int id){return prefs.getString(Library.key(id,"label"),"配置 "+(id+1));}
    boolean rules(){return profile!=null&&!profile.rules.isEmpty()&&prefs.getBoolean(field("rule"),false);}
    Set<String> stars(){
        return new HashSet<>(prefs.getStringSet(field("stars"),Collections.emptySet()));
    }
    boolean star(int idx){
        Set<String> ids=stars();
        String key=Integer.toString(idx);
        boolean add=ids.add(key);
        if(!add)ids.remove(key);
        prefs.edit().putStringSet(field("stars"),ids).apply();
        return add;
    }
    void rename(String name){
        String value=Library.label(name);
        for(int i=0;i<Library.LIMIT;i++){
            if(i!=slot&&(("配置 "+(i+1)).equals(value)||(vault.exists(i)&&label(i).equalsIgnoreCase(value))))
                throw new IllegalArgumentException("已有同名配置");
        }
        prefs.edit().putString(field("label"),value).apply();
    }
    boolean running(){Core c=live;return c!=null&&c.alive();}
    boolean reserved(){return loading||busy||starting||stopping;}
    boolean locked(){return reserved()||live!=null;}
    Core newCore()throws Exception{return new Core(bin,dir,Profile.PORT);}
    void prepareData()throws Exception{
        String release="94df3e253b6e43755379ad348867b099fee58040";
        boolean refresh=!release.equals(prefs.getString("data",""));
        for(String name:new String[]{"geoip.metadb","geosite.dat"}){
            File target=new File(dir,name),temp=new File(dir,name+".part");
            if(!refresh&&target.exists()&&target.length()>0)continue;
            try(InputStream src=getAssets().open(name);FileOutputStream dest=new FileOutputStream(temp)){
                byte[] b=new byte[32768];int n;
                while((n=src.read(b))!=-1)dest.write(b,0,n);
                dest.getFD().sync();
            }
            if(!temp.renameTo(target))throw new IOException();
        }
        if(refresh)prefs.edit().putString("data",release).apply();
    }
    String network(){
        try{
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            if(n==null)return "未联网";
            if(n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))return "Wi-Fi";
            if(n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))return "蜂窝";
            if(n.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH))return "蓝牙";
            return "其他网络";
        }catch(RuntimeException e){return "网络未知";}
    }
    List<String> dns(){
        List<String> values=new ArrayList<>();
        try{
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            LinkProperties info=cm.getLinkProperties(cm.getActiveNetwork());
            if(info!=null)for(InetAddress addr:info.getDnsServers()){
                if(addr.isLoopbackAddress()||addr.isAnyLocalAddress()||addr.isLinkLocalAddress())continue;
                String ip=addr.getHostAddress();
                if(ip!=null)values.add(ip.split("%")[0]);
            }
        }catch(Exception ignored){}
        return values;
    }
    interface Job {String run()throws Exception;}
    void work(Job task,Consumer<String> onDone){
        if(busy||loading||starting||stopping){onDone.accept("请稍候");return;}
        busy=true;
        worker.execute(()->{
            String msg;
            try{msg=task.run();}
            catch(Profile.Problem e){msg=e.getMessage();}
            catch(SocketTimeoutException e){msg="连接超时，请检查网络和节点";}
            catch(UnknownHostException e){msg="域名解析失败，请检查网络";}
            catch(javax.net.ssl.SSLException e){msg="TLS 校验失败，请检查时间和地址";}
            catch(Exception e){msg="未完成，请检查网络或配置";}
            catch(StackOverflowError e){msg="配置嵌套过深";}
            final String result=msg;
            main.post(()->{busy=false;onDone.accept(result);notifyUi();});
        });
    }
    void requireIdle()throws Profile.Problem {
        if(live!=null||starting||stopping)throw new Profile.Problem("请先停止代理");
    }
    String save(byte[] bytes)throws Exception{return importData(bytes,"",false,false);}
    String subscription(String address,boolean update,boolean confirmedHttp)throws Exception{
        if(update&&!url.equals(address))throw new Profile.Problem("配置已变更，请重试");
        return importData(null,address,update,confirmedHttp);
    }
    private String importData(byte[] bytes,String addr,boolean update,boolean confirmedHttp)throws Exception{
        requireIdle();
        int dest=update?slot:Library.first(vault.occupied(),false);
        if(dest<0)throw new Profile.Problem("配置库已满，请先删除一份配置");
        if(update&&(profile==null||url.isEmpty()))throw new Profile.Problem("当前没有可更新的订阅");
        String value=addr.trim();
        if(value.length()>8192)throw new Profile.Problem("订阅地址过长");
        if(!value.isEmpty())bytes=Profile.download(value,confirmedHttp);
        Profile p=Profile.parse(bytes,true);
        try(Core trial=newCore()){trial.launch(p,0,false,dns(),true);}
        int pos=update?Library.translate(profile.names,index(),p.names):0;
        Set<String> kept=update?Library.remap(profile.names,stars(),p.names):Collections.emptySet();
        // Do not change the active selection until validation and the atomic write succeed.
        vault.save(dest,p,value);
        profile=p;url=value;slot=dest;
        SharedPreferences.Editor edit=prefs.edit().putInt("active",slot)
            .putInt(field("index"),Math.max(0,pos)).putBoolean(field("rule"),false)
            .putStringSet(field("stars"),kept);
        if(!update)edit.remove(field("label"));
        edit.apply();
        message="";
        return label(slot)+" 已保存 "+p.names.size()+" 个节点"+(p.skipped>0?"，跳过 "+p.skipped+" 项":"")
            +(pos<0?"。原节点已移除，请重新选择":"");
    }
    String activate(int dest)throws Exception{
        if(starting||stopping||dest<0||dest>=Library.LIMIT)throw new Profile.Problem("请稍后重试");
        Core current=live;
        Vault.Saved next=vault.load(dest);
        if(current!=null){
            List<String> resolvers=dns();
            boolean byRule=!next.profile.rules.isEmpty()&&prefs.getBoolean(Library.key(dest,"rule"),false);
            int pick=prefs.getInt(Library.key(dest,"index"),0);
            if(pick<0||pick>=next.profile.names.size())pick=0;
            if(byRule)prepareData();
            if(stopping||!current.alive())throw new Profile.Problem("代理已停止");
            try{
                current.reload(next.profile,pick,byRule,resolvers,JSONObject::quote);
            }catch(Exception ex){
                if(stopping||!current.alive())throw new Profile.Problem("代理已停止");
                try{
                    current.reload(profile,index(),rules(),resolvers,JSONObject::quote);
                }catch(Exception rollback){
                    main.post(()->{if(live==current&&relay!=null)relay.end("切换中断，请检查配置");});
                    throw new Profile.Problem("无法恢复原连接，已请求停止代理");
                }
                throw new Profile.Problem("切换未完成，已重新载入原配置");
            }
            if(stopping||!current.alive())throw new Profile.Problem("代理已停止");
        }
        profile=next.profile;url=next.url;slot=dest;message="";
        prefs.edit().putInt("active",dest).apply();
        return "正在使用 "+label(dest);
    }
    String mode(boolean rule)throws Exception{
        if(live!=null||profile==null)throw new Profile.Problem("请先停止代理");
        if(rule){
            if(profile.rules.isEmpty())throw new Profile.Problem("配置依赖外部规则或没有可用规则");
            prepareData();
            try(Core trial=newCore()){trial.launch(profile,index(),true,dns(),true);}
        }
        prefs.edit().putBoolean(field("rule"),rule).apply();return rule?"已启用配置分流":"已启用手动选择";
    }
    String choose(String group,String name)throws Exception{
        int n=profile.names.indexOf(name);
        if(!rules()&&n<0)throw new Profile.Problem("找不到该节点");
        if(running())live.select(group,new JSONObject().put("name",name).toString());
        else if(rules())throw new Profile.Problem("请先启动代理");
        if(!rules())prefs.edit().putInt(field("index"),n).apply();
        return "已切换到 "+name;
    }
    String erase(int dest)throws Exception{
        requireIdle();
        vault.remove(dest);
        SharedPreferences.Editor edit=prefs.edit();
        for(String k:new String[]{"index","rule","label","stars"})edit.remove(Library.key(dest,k));
        edit.apply();
        if(dest==slot){
            profile=null;url="";message="";
            int other=Library.first(vault.occupied(),true);
            if(other>=0){
                try{return "已删除，"+activate(other);}
                catch(Exception e){message="请从配置库重新选择";return "已删除，未能载入下一份配置";}
            }
            prefs.edit().remove("active").apply();slot=0;
        }
        return "已删除这份配置";
    }
    String probe()throws Exception{
        Core c=live;
        if(c==null||!c.alive())throw new Profile.Problem("请先启动代理");
        long begin=System.nanoTime();
        Proxy proxy=new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",Profile.PORT));
        HttpURLConnection t=(HttpURLConnection)new URL("https://example.com/").openConnection(proxy);
        try{
            t.setConnectTimeout(7000);t.setReadTimeout(7500);
            t.setUseCaches(false);t.setInstanceFollowRedirects(false);t.setRequestMethod("HEAD");
            t.setRequestProperty("Connection","close");
            int code=t.getResponseCode();
            if(c!=live||!running())return "已停止";
            if(code<200||code>=400)return "测试站返回 "+code;
            return "请求成功 · "+((System.nanoTime()-begin)/1000000)+" ms"+(rules()?"（按分流规则）":"");
        }finally{t.disconnect();}
    }
}
