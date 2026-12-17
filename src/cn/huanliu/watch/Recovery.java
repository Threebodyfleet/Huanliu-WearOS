package cn.huanliu.watch;
import android.content.*;
public final class Recovery extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i){
        WatchApp app=(WatchApp)c.getApplicationContext();
        if(Relay.TIMER.equals(i.getAction())&&app.relay!=null){
            app.relay.checkDeadline();
            return;
        }
        final PendingResult pending=goAsync();
        app.worker.execute(()->{
            try{if(!app.running())app.link.clear();}
            finally{pending.finish();}
        });
    }
}
