package cn.huanliu.watch;

import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.os.UserManager;
import android.provider.Settings;

/** Optional, explicit integration. Do not replace a VPN, PAC, administrator or Wi-Fi proxy. */
final class SystemLink {
    static final String ADDRESS="127.0.0.1:"+Profile.PORT;
    static final String AUTH="android.permission.WRITE_SECURE_SETTINGS";
    static final String OWN="our_proxy";
    private final Context ctx;
    private final SharedPreferences prefs;
    SystemLink(Context c){
        ctx=c.getApplicationContext();
        prefs=ctx.getSharedPreferences("link",Context.MODE_PRIVATE);
    }
    boolean owns(){return prefs.getBoolean(OWN,false);}
    private String setting(){
        String v=Settings.Global.getString(ctx.getContentResolver(),Settings.Global.HTTP_PROXY);
        return v==null?"":v.trim();
    }
    private ProxyInfo current(){return ctx.getSystemService(ConnectivityManager.class).getDefaultProxy();}
    private boolean matches(ProxyInfo p){
        return p!=null&&"127.0.0.1".equals(p.getHost())&&p.getPort()==Profile.PORT;
    }
    boolean active(){
        try{return owns()&&ADDRESS.equals(setting())&&matches(current());}
        catch(Exception ignored){return false;}
    }
    String blocked(){
        try{
            if(ctx.checkSelfPermission(AUTH)!=PackageManager.PERMISSION_GRANTED)
                return "未授权。可在电脑助手里选择「授权系统代理」。";
            UserManager u=ctx.getSystemService(UserManager.class);
            DevicePolicyManager d=ctx.getSystemService(DevicePolicyManager.class);
            if(u.isManagedProfile()||u.hasUserRestriction(UserManager.DISALLOW_CONFIG_VPN)
                    ||u.hasUserRestriction(UserManager.DISALLOW_CONFIG_WIFI)
                    ||u.hasUserRestriction(UserManager.DISALLOW_NETWORK_RESET)
                    ||(d!=null&&d.isOrganizationOwnedDeviceWithManagedProfile()))return "设备管理策略限制网络配置";
            ConnectivityManager cm=ctx.getSystemService(ConnectivityManager.class);
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            if(n!=null&&n.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return "已有 VPN 在运行";
            String cur=setting();
            if(current()!=null||(!cur.isEmpty()&&!":0".equals(cur)))
                return "检测到已有代理，已保留原设置";
        }catch(Exception ignored){return "系统不允许读取代理设置";}
        return null;
    }
    synchronized String enable(){
        if(active())return null;
        String why=blocked();if(why!=null)return why;
        if(!prefs.edit().putBoolean(OWN,true).commit())return "无法保存恢复标记";
        try{
            if(Settings.Global.putString(ctx.getContentResolver(),Settings.Global.HTTP_PROXY,ADDRESS)){
                for(int i=0;i<25;i++){if(active())return null;Core.pause(100);}
            }
        }catch(Exception ignored){}
        return clear()?"系统未应用代理，保留本机模式":"请检查系统代理并使用电脑恢复";
    }
    synchronized boolean clear(){
        if(!owns())return true;
        try{
            String v=setting();
            if(ADDRESS.equals(v)){
                if(!Settings.Global.putString(ctx.getContentResolver(),Settings.Global.HTTP_PROXY,":0"))return false;
                for(int i=0;i<20&&matches(current());i++)Core.pause(100);
            }
            if(matches(current())||ADDRESS.equals(setting()))return false;
            return prefs.edit().remove(OWN).commit();
        }catch(Exception ignored){return false;}
    }
}
