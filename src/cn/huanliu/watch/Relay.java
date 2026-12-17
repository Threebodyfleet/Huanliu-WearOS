package cn.huanliu.watch;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.IOException;

public final class Relay extends Service {
    static final String STOP="cn.huanliu.watch.STOP";
    static final String TIMER="cn.huanliu.watch.TIMER";
    private static final int ID=180;
    private static final String CHANNEL="relay";
    private WatchApp app;
    private volatile boolean shutdown;
    private volatile Core owner;
    private final Runnable deadlineCheck=this::checkDeadline;
    private PendingIntent timer;

    @Override public void onCreate(){
        super.onCreate();
        app=(WatchApp)getApplication();
        timer=PendingIntent.getBroadcast(this,17,new Intent(this,Recovery.class).setAction(TIMER),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"本机代理",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    Notification notification(String text){
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent ui=PendingIntent.getActivity(this,0,new Intent(this,Home.class),flags);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Relay.class).setAction(STOP),flags);
        return new Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.status).setContentTitle("环流").setContentText(text)
            .setContentIntent(ui).setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止代理",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||STOP.equals(intent.getAction())){end("");return START_NOT_STICKY;}
        if(shutdown||owner!=null||app.live!=null)return START_NOT_STICKY;
        try{startForeground(ID,notification("正在启动本机代理"));}
        catch(RuntimeException error){end("系统不允许启动前台服务");return START_NOT_STICKY;}
        app.starting=true;app.message="";app.notifyUi();
        app.worker.execute(()->{
            try{
                if(app.profile==null||shutdown)throw new IOException();
                if(app.rules())app.prepareData();
                Core c=app.newCore();owner=c;
                if(shutdown){c.close();return;}
                c.launch(app.profile,app.index(),app.rules(),app.dns(),false);
                if(shutdown){c.close();return;}
                app.main.post(()->{
                    if(shutdown){c.close();return;}
                    app.live=c;app.relay=this;app.startedAt=SystemClock.elapsedRealtime();app.starting=false;
                    getSystemService(NotificationManager.class).notify(ID,notification("本机代理运行中 · 127.0.0.1:"+Profile.PORT));
                    app.notifyUi();
                });
                Thread monitor=new Thread(()->{
                    try{c.waitExit();}catch(InterruptedException ex){Thread.currentThread().interrupt();}
                    app.main.post(()->{if(!shutdown&&c==owner)end("内核已退出，请检查网络后重新启动");});
                },"core-watch");
                monitor.setDaemon(true);monitor.start();
            }catch(Exception ex){
                String msg=ex instanceof Profile.Problem?ex.getMessage():"启动失败，请检查配置和本机网络";
                app.main.post(()->end(msg));
            }
        });
        return START_NOT_STICKY;
    }
    // Inexact alarm covers idle, the main-loop callback handles an awake watch.
    void setTimer(int minutes){
        if(shutdown||app.relay!=this)return;
        clearTimer();
        if(minutes>0){
            long ms=minutes*60000L;
            app.stopAt=SystemClock.elapsedRealtime()+ms;
            app.main.postDelayed(deadlineCheck,ms);
            try{
                getSystemService(AlarmManager.class).setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,app.stopAt,timer);
            }catch(RuntimeException e){
                android.widget.Toast.makeText(this,"休眠期间可能延后停止",android.widget.Toast.LENGTH_SHORT).show();
            }
        }
        app.notifyUi();
    }
    void checkDeadline(){
        if(app.relay==this&&app.stopAt>0&&SystemClock.elapsedRealtime()>=app.stopAt)end("已按时长设置停止代理");
    }
    private void clearTimer(){
        app.main.removeCallbacks(deadlineCheck);
        app.stopAt=0L;
        try{getSystemService(AlarmManager.class).cancel(timer);}catch(RuntimeException ignored){}
    }
    void end(String text){
        if(shutdown)return;
        shutdown=true;app.stopping=true;app.starting=false;clearTimer();app.relay=null;app.notifyUi();
        if(app.live==null&&owner!=null)owner.close();
        app.worker.execute(()->{
            boolean ok=app.link.clear();
            if(owner!=null)owner.close();
            app.main.post(()->{
                app.message=ok?text:"系统代理仍需恢复，请打开系统代理页";
                app.stopping=false;app.live=null;app.startedAt=0;
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();app.notifyUi();
            });
        });
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onDestroy(){
        if(!shutdown)end("系统已停止代理");
        super.onDestroy();
    }
}
