package cn.huanliu.watch;
import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.graphics.Typeface;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import java.util.function.Consumer;

public final class Home extends Face {
    WatchApp app;
    Meter meter;
    int site;
    final Map<String,Integer> timings=new HashMap<>();
    Profile measured;
    Core measuredCore;
    @Override void screen(String p,String title){
        cancelMeter();super.screen(p,title);
    }
    void cancelMeter(){if(meter!=null){meter.cancel();meter=null;}}
    private static final int OPEN=701,NOTIF=702;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        app=(WatchApp)getApplication();
        root();
    }
    @Override protected void onResume(){
        super.onResume();app.changed=()->{
            if("home".equals(page))home();
            else if("system".equals(page))system();
            else if(("timer".equals(page)||"stats".equals(page)||"speed".equals(page)
                ||"measure".equals(page)||"rate".equals(page))&&!app.running())root();
        };
        if(app.relay!=null)app.relay.checkDeadline();
        if("home".equals(page)||("speed".equals(page)&&!app.running()))root();
    }
    @Override protected void onPause(){app.changed=null;super.onPause();}
    @Override protected void onStop(){
        super.onStop();
        if(meter!=null){cancelMeter();root();}
        if(receiver!=null){cancelReceive();root();}
    }
    @Override void back(){
        if("busy".equals(page)&&app.busy){say("操作完成后可返回");return;}
        super.back();
    }
    @Override void home(){
        int scroll="home".equals(page)&&view!=null?view.getScrollY():0;
        screen("home",null);
        boolean on=app.running(),none=app.profile==null,wait=app.reserved();
        boolean sys=app.link.active();
        String action=app.loading?"正在读取":app.stopping?"正在停止":app.starting?"正在启动":app.busy?"处理中":
            none?"导入配置":on?"停止代理":"启动代理";
        String label=none?"环 流":app.label(app.slot);
        TextView brand=text(none?label:label+"  ⌄",10.5f,none?SECOND:MINT,92,19,true);
        brand.setSingleLine(true);brand.setLetterSpacing(.04f);
        brand.setContentDescription(none?"环流":label+"，打开配置库");
        brand.setOnClickListener(v->{if(!app.reserved())go(this::profiles);});
        hero(on,none,wait,action,this::toggle);
        text(action,16.4f,wait?GOLD:ICE,146,22,true).setOnClickListener(v->toggle());
        String desc=wait?"请稍候":none?"添加 Clash 节点":!on?"未连接":sys?"系统代理已启用":"仅本机  ·  17890";
        text(desc,11.1f,on?MINT:SECOND,145,17,false);
        gap(4);
        if(!app.message.isEmpty()){warn(app.message);}
        if(!none&&!wait){
            String node=app.rules()?"配置分流  ›":app.profile.names.get(app.index())+"  ›";
            TextView t=text(node,12.2f,MINT,133,36,true);t.setSingleLine(true);t.setMinHeight(touch(36));t.setPadding(px(9),0,px(9),0);t.setBackground(pill(DARK));
            t.setOnClickListener(v->openNodes());
        }else if(!wait){
            text("⌄",17,MINT,52,26,false).setOnClickListener(v->view.smoothScrollBy(0,px(130)));
        }
        gap(16);
        if(on){
            compact("切换配置",()->go(this::profiles),"节点测速",()->go(this::speed));
            button("检测连接",()->go(this::verify));
            button(sys?"系统代理 · 开":"系统代理 · 关",()->go(this::system));
            button(app.stopAt>0?"停止 · "+Library.left(app.stopAt,SystemClock.elapsedRealtime()):"定时停止",()->go(this::timer));
            button("本次用量与网络",()->go(this::stats));
            button("本机代理地址",()->go(this::address));
        }else if(app.link.owns()){
            chip("恢复系统代理",0xff39241c,GOLD,()->go(this::system));
        }
        if(!none)button("选择节点",this::openNodes);
        if(!on)button(none?"添加配置":"管理配置",()->go(this::manage));
        if(!on&&!app.link.owns())button("系统代理",()->go(this::system));
        button("使用说明",()->go(this::about));
        if(scroll>0)view.post(()->{if("home".equals(page))view.scrollTo(0,scroll);});
    }
    void toggle(){
        if(app.reserved()){say("请稍候");return;}
        if(app.live!=null){stop();return;}
        if(app.profile==null){go(this::manage);return;}
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!app.prefs.getBoolean("asked",false)){
            app.prefs.edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIF);
        }else start();
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] grants){
        super.onRequestPermissionsResult(req,p,grants);
        if(req==NOTIF)start();
    }
    void start(){
        if(app.locked()||app.profile==null)return;
        app.starting=true;app.message="";
        try{startForegroundService(new Intent(this,Relay.class));}
        catch(RuntimeException e){app.starting=false;app.message="请在前台重新启动";}
        root();
    }
    void stop(){
        try{startService(new Intent(this,Relay.class).setAction(Relay.STOP));}
        catch(Exception e){say("请用通知栏停止");}
    }
    void task(String title,WatchApp.Job work){
        if(app.reserved()){say("请稍候");return;}
        screen("busy",title);hero(false,false,true,title,()->{});note("请稍候");
        app.work(work,msg->{
            if(isFinishing()||isDestroyed())return;
            if("busy".equals(page)){
                history.clear();
                replace(()->info("操作结果",msg));
            }else say(msg);
        });
    }
    void openNodes(){
        if(app.reserved()||app.profile==null)return;
        if(app.rules()){
            if(!app.running()){go(()->info("配置分流","启动后可选择策略组。也可在管理配置中改用手动模式。"));return;}
            go(this::groups);
        }else go(()->nodes("",false,0));
    }
    void entry(String title,String hint,String value,Consumer<String> submit){
        screen("edit",title);
        EditText box=new EditText(this);
        box.setTextColor(ICE);box.setHintTextColor(SECOND);box.setHint(hint);box.setSingleLine(true);
        box.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,font(13));
        box.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        box.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);box.setSaveEnabled(false);
        box.setText(value);box.setSelection(value.length());
        stack.addView(box,new LinearLayout.LayoutParams(px(144),px(45)));
        Runnable commit=()->{
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(box.getWindowToken(),0);
            try{submit.accept(box.getText().toString().trim());}catch(IllegalArgumentException e){say(e.getMessage());}
        };
        box.setOnEditorActionListener((v,what,event)->{if(what==EditorInfo.IME_ACTION_DONE){commit.run();return true;}return false;});
        gap(7);primary("确定",commit);done();
    }
    void nodes(String query,boolean starsOnly,int part){
        if(app.profile==null||app.rules()){root();return;}
        syncMeasurements();
        List<String> names=app.profile.names;
        Set<String> stars=app.stars();
        List<String> display=Library.filter(names,stars,query,starsOnly);
        int pageNo=Math.min(part,Math.max(0,(display.size()-1)/12)),start=pageNo*12;
        int last=Math.min(display.size(),start+12);
        screen("nodes",starsOnly?"我的收藏":"选择节点");
        if(query.isEmpty())compact(starsOnly?"显示全部":"收藏 "+stars.size(),()->replace(()->nodes("",!starsOnly,0)),
            "搜索",()->go(()->entry("搜索节点","输入名称","",q->replace(()->nodes(q,starsOnly,0)))));
        else button("清除搜索 · "+query,()->replace(()->nodes("",starsOnly,0)));
        if(display.isEmpty())note(starsOnly?"点节点旁的星号即可收藏":"没有匹配的节点");
        else if(display.size()>12)note((start+1)+" – "+last+" / "+display.size());
        if(start>0)button("上一页",()->replace(()->nodes(query,starsOnly,pageNo-1)));
        for(int i=start;i<last;i++){
            String name=display.get(i);int idx=names.indexOf(name);
            boolean current=idx==app.index(),star=stars.contains(Integer.toString(idx));
            LinearLayout row=row();
            String hint=timings.containsKey(name)?"\n"+timing(timings.get(name)):"";
            TextView t=cell(row,(current?"✓  ":"")+name+hint,112,current?DARK:PANEL,current?MINT:ICE,
                ()->task("切换节点",()->app.choose(Profile.GROUP,name)));
            t.setMaxLines(3);
            TextView s=cell(row,star?"★":"☆",41,PANEL,star?GOLD:SECOND,()->{
                if(app.reserved())return;
                boolean added=app.star(idx);
                int y=view.getScrollY();
                nodes(query,starsOnly,pageNo);
                ScrollView target=view;target.post(()->target.scrollTo(0,y));
                say(added?"已收藏":"已取消收藏");
            });
            s.setContentDescription((star?"取消收藏 ":"收藏 ")+name);
            s.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(18));
            gap(5);
        }
        if(app.running()&&start<last)button("测速本页",()->go(()->speedPage(new ArrayList<>(display.subList(start,last)),0)));
        if(last<display.size())button("下一页",()->replace(()->nodes(query,starsOnly,pageNo+1)));
        done();
    }
    LinearLayout row(){
        LinearLayout line=new LinearLayout(this);
        line.setGravity(Gravity.CENTER);stack.addView(line,new LinearLayout.LayoutParams(px(164),-2));return line;
    }
    TextView cell(LinearLayout line,String s,int w,int bg,int fg,Runnable run){
        TextView t=new TextView(this);t.setText(s);t.setGravity(Gravity.CENTER);t.setTextColor(fg);
        t.setMinHeight(touch(41));t.setPadding(px(5),px(6),px(5),px(6));t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.DEFAULT_BOLD);t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,font(12));
        t.setBackground(pill(bg));t.setOnClickListener(v->run.run());t.setFocusable(true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(w),-2);
        if(line.getChildCount()>0)lp.leftMargin=px(4);
        line.addView(t,lp);return t;
    }
    void compact(String a,Runnable x,String b,Runnable y){
        LinearLayout r=row();cell(r,a,76,DARK,MINT,x);cell(r,b,76,DARK,MINT,y);gap(6);
    }
    void groups(){
        screen("groups","策略组");
        if(app.profile.selectors.isEmpty())note("此配置没有手动策略组");
        for(String group:app.profile.selectors)button(group,()->readGroup(group));
        done();
    }
    void readGroup(String group){
        if(!app.running()||app.reserved()){say("请先启动");return;}
        screen("getgroup","正在读取");
        ArrayList<String> all=new ArrayList<>();String[] now={""};
        app.work(()->{
            JSONObject o=new JSONObject(app.live.call("GET","/proxies/"+Uri.encode(group),null));
            now[0]=o.getString("now");JSONArray children=o.getJSONArray("all");
            for(int i=0;i<children.length();i++)all.add(children.getString(i));
            return "";
        },msg->{if(!"getgroup".equals(page)||isFinishing())return;
            if(msg.isEmpty())go(()->list(group,all,now[0],0));else info("读取失败",msg);
        });
    }
    void list(String group,List<String> all,String selected,int part){
        screen("list",app.rules()?group:"选择节点");
        int start=part*16,end=Math.min(start+16,all.size());
        note((start+1)+" – "+end+"  /  "+all.size());
        if(part>0)button("上一页",()->replace(()->list(group,all,selected,part-1)));
        for(int i=start;i<end;i++){
            String name=all.get(i);boolean active=name.equals(selected);
            TextView t=chip((active?"✓  ":"")+name,active?DARK:PANEL,active?MINT:ICE,
                ()->task("切换节点",()->app.choose(group,name)));
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(12));t.setMaxLines(3);
        }
        if(end<all.size())button("下一页",()->replace(()->list(group,all,selected,part+1)));
        done();
    }
    void manage(){
        screen("manage",app.profile==null?"添加配置":"管理配置");
        if(app.locked()){
            warn("修改配置前，请先在首页停止代理。");primary("回到首页",this::root);done();return;
        }
        if(app.profile!=null){
            note(app.label(app.slot)+" · "+app.profile.names.size()+" 个节点");
            primary("配置库",()->go(this::profiles));
            button("添加新配置",()->go(this::addProfile));
        }else{
            if(Library.first(app.vault.occupied(),true)>=0)button("配置库",()->go(this::profiles));
            addChoices();
        }
        if(!app.url.isEmpty())button("更新订阅",()->subscription(app.url,true));
        if(app.profile!=null){
            if(!app.profile.rules.isEmpty())button(app.rules()?"改用手动模式":"按配置分流",()->go(this::mode));
            else note("当前配置使用手动选择。原分流规则需要额外文件或不受支持。");
        }
        done();
    }
    void addProfile(){screen("add","添加配置");addChoices();done();}
    void addChoices(){
        if(Library.first(app.vault.occupied(),false)<0){warn("已保存 6 份配置，请先在配置库中删除一份。");return;}
        note("只导入你信任的 Clash 配置");
        primary("电脑传入",()->go(this::receive));
        button("输入订阅链接",()->go(this::enter));
        button("选择 YAML 文件",this::open);
        note("导入后自动切换到新配置。仅含远程节点列表时，会访问配置中的 HTTPS 地址。");
    }
    void profiles(){
        screen("profiles","配置库");
        if(app.reserved()){warn("请稍候");done();return;}
        boolean[] used=app.vault.occupied();int count=0;
        for(boolean b:used)if(b)count++;
        note(count+" / "+Library.LIMIT+(app.running()?" · 运行中切换":" · 点击管理"));
        for(int i=0;i<used.length;i++)if(used[i]){
            int id=i;boolean selected=app.profile!=null&&id==app.slot;
            chip((selected?"✓  ":"")+app.label(id),selected?DARK:PANEL,selected?MINT:ICE,()->go(()->profile(id)));
        }
        if(app.running())note("添加、重命名或删除配置前请先停止。");
        else if(count<Library.LIMIT)primary("添加配置",()->go(this::addProfile));done();
    }
    void profile(int id){
        screen("profile",app.label(id));
        if(app.running()){
            if(id==app.slot)note("当前正在使用");
            else{
                note("保留定时和系统代理，现有连接会断开。");
                primary("切换到此配置",()->task("切换配置",()->app.activate(id)));
            }
            done();return;
        }
        if(app.slot==id&&app.profile!=null){
            note("当前使用 · "+app.profile.names.size()+" 个节点");
            primary("重命名",()->go(()->entry("重命名","最多 16 个字",app.label(id),s->{app.rename(s);back();})));
        }else primary("切换到此配置",()->task("切换配置",()->app.activate(id)));
        chip("删除配置",0xff372123,RED,()->go(()->{
            screen("delete","删除配置");warn("将移除「"+app.label(id)+"」的节点、收藏和地址，无法撤销。");
            chip("确认删除",0xff372123,RED,()->task("删除配置",()->app.erase(id)));done();}));
        done();
    }
    void mode(){
        boolean rule=!app.rules();
        screen("mode",rule?"按配置分流":"手动节点");
        note(rule?"按内置策略组与规则路由。部分请求可能直连，自动组会发起测速。":"进入本机代理的请求都会使用选中节点。");
        primary("确认切换",()->task("检查模式",()->app.mode(rule)));done();
    }
    void receive(){
        screen("receive","电脑传入");
        note("在环流助手中输入此码");
        TextView code=text("······",23,MINT,156,37,true);
        code.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);code.setLetterSpacing(.1f);
        note("仅本次有效 · 150 秒");
        button("取消",this::back);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Receive r=new Receive();receiver=r;
        r.begin(new Receive.Listener(){
            public void ready(String pin){runOnUiThread(()->{if(receiver==r)code.setText(pin);});}
            public void loaded(byte[] data,boolean address){runOnUiThread(()->{
                if(receiver==r&&address){
                    String url=new String(data,StandardCharsets.UTF_8);
                    Arrays.fill(data,(byte)0);cancelReceive();subscription(url,false);
                }else if(receiver==r)task("检查配置",()->{
                    try{return app.save(data);}
                    finally{Arrays.fill(data,(byte)0);}
                });
                else Arrays.fill(data,(byte)0);
            });}
            public void ended(String msg){runOnUiThread(()->{if(receiver==r)info("接收结束",msg);});}
        });
    }
    void subscription(String value,boolean update){
        final java.net.URL url;
        try{url=Profile.address(value);}catch(Profile.Problem e){info("链接无效",e.getMessage());return;}
        String title=update?"更新订阅":"导入订阅";
        if("https".equalsIgnoreCase(url.getProtocol())){
            task(title,()->app.subscription(value,update,false));return;
        }
        screen("http","明文 HTTP");
        text(url.getHost(),12,ICE,139,20,true).setMaxLines(3);gap(4);
        warn("链接和节点可能被读取或篡改。只在可信网络中继续。");
        primary("本次允许",()->task(title,()->app.subscription(value,update,true)));
        button("取消",this::root);
    }
    void enter(){
        screen("enter","订阅链接");note("HTTP 或 HTTPS，建议使用 HTTPS");
        EditText field=new EditText(this);
        field.setSingleLine(true);field.setTextColor(ICE);field.setHint("https://");field.setHintTextColor(SECOND);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,font(13));
        field.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        stack.addView(field,new LinearLayout.LayoutParams(px(152),px(44)));
        gap(7);primary("导入订阅",()->{
            String value=field.getText().toString().trim();
            if(value.isEmpty()){say("请输入地址");return;}
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(),0);
            field.setText("");subscription(value,false);
        });done();
    }
    void open(){
        Intent it=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(it,OPEN);}
        catch(Exception e){go(()->info("文件选择","系统没有可用的文件选择器，请改用电脑传入。"));}
    }
    @Override protected void onActivityResult(int r,int result,Intent data){
        super.onActivityResult(r,result,data);
        if(r==OPEN&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri u=data.getData();
            if("content".equals(u.getScheme()))task("检查配置",()->app.save(Profile.read(getContentResolver().openInputStream(u))));
        }
    }
    void timer(){
        screen("timer","定时停止");
        if(!app.running()||app.relay==null){note("请先启动代理");done();return;}
        if(app.stopAt>0){
            note(Library.left(app.stopAt,SystemClock.elapsedRealtime())+"停止");
            primary("取消定时",()->setDeadline(0));
        }else note("仅本次运行有效");
        compact("1 分钟",()->setDeadline(1),"15 分钟",()->setDeadline(15));
        compact("30 分钟",()->setDeadline(30),"1 小时",()->setDeadline(60));
        button("2 小时",()->setDeadline(120));
        note("到时自动停止并恢复代理设置。深度休眠时可能延后。");done();
    }
    void setDeadline(int minutes){
        Relay service=app.relay;if(service==null){root();return;}
        service.setTimer(minutes);root();
        say(minutes==0?"已取消定时":minutes+" 分钟后停止");
    }
    void stats(){
        screen("stats","本次运行");
        if(!app.running()){note("请先启动代理");done();return;}
        long seconds=(SystemClock.elapsedRealtime()-app.startedAt)/1000;
        text(String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60),
            17,MINT,146,27,true);
        note(app.network()+" · "+(app.link.active()?"系统代理":"仅本机"));
        TextView up=text("正在读取用量",12,ICE,154,21,true);
        TextView down=text("",12,ICE,154,21,true);
        gap(6);
        button("刷新",()->{if(!app.reserved())stats();});
        button("定时停止",()->go(this::timer));
        note("仅统计本次经内核的流量。页面按需读取，不在后台持续刷新。");done();
        if(app.reserved()){up.setText("请稍后刷新");return;}
        long[] bytes=new long[2];
        app.work(()->{
            JSONObject o=new JSONObject(app.live.call("GET","/connections",null));
            bytes[0]=o.getLong("uploadTotal");bytes[1]=o.getLong("downloadTotal");return "";
        },status->{
            if(!status.isEmpty()){up.setText("用量暂时不可用");return;}
            up.setText("上传    "+Library.traffic(bytes[0]));
            down.setText("下载    "+Library.traffic(bytes[1]));
        });
    }
    void syncMeasurements(){
        if(measured!=app.profile||measuredCore!=app.live){
            timings.clear();measured=app.profile;measuredCore=app.live;
        }
    }
    String timing(int ms){return ms>0?ms+" ms":"未连通";}
    void speed(){
        syncMeasurements();
        if(!app.running()||app.profile==null){root();return;}
        speedPage(Library.filter(app.profile.names,app.stars(),"",false),0);
    }
    void speedPage(List<String> choices,int part){
        syncMeasurements();
        if(!app.running()||choices.isEmpty()){root();return;}
        screen("speed","节点测速");
        int from=part*12,to=Math.min(from+12,choices.size());
        List<String> batch=new ArrayList<>(choices.subList(from,to));
        note("延迟 · "+(site==0?"example.com":"www.baidu.com"));
        primary("测本页 "+batch.size()+" 个节点",()->measure(batch));
        if(!app.rules()){
            String selected=app.profile.names.get(app.index());
            compact("测当前",()->measure(Collections.singletonList(selected)),"测下载",()->go(this::rate));
        }
        button("切换测试站",()->{
            site=1-site;timings.clear();speedPage(choices,part);
        });
        if(choices.size()>12)note((from+1)+" – "+to+" / "+choices.size());
        if(from>0)button("上一页",()->replace(()->speedPage(choices,part-1)));
        if(to<choices.size())button("下一页",()->replace(()->speedPage(choices,part+1)));
        note("点击单个节点测延迟。每次只测所选节点。");
        for(String name:batch){
            String label=timings.containsKey(name)?name+"\n"+timing(timings.get(name)):name;
            button(label,()->measure(Collections.singletonList(name)));
        }
        done();
    }
    void measure(List<String> names){
        if(app.reserved()||!app.running()){root();return;}
        screen("measure","正在测速");
        TextView number=text("0 / "+names.size(),22,MINT,141,34,true);
        TextView current=text("正在连接",12,SECOND,145,34,false);
        current.setMaxLines(2);gap(7);
        button("取消测速",()->{cancelMeter();currentScreen();});
        Meter request=new Meter(app.live);meter=request;
        String target=Meter.SITES[site];
        int[] completed={0};
        for(String name:names)request.submit(()->{
            int ms=0;
            try{ms=new JSONObject(request.core.latency(name,target)).getInt("delay");}catch(Exception ignored){}
            int result=ms;
            app.main.post(()->{
                if(request!=meter||!request.active()||isDestroyed()||isFinishing())return;
                timings.put(name,result);completed[0]++;
                number.setText(completed[0]+" / "+names.size());current.setText(name+" · "+timing(result));
                if(completed[0]==names.size())results(names);
            });
        });
    }
    void currentScreen(){if(current!=null)current.run();else root();}
    void results(List<String> names){
        screen("speed","测速结果");
        List<String> ranked=new ArrayList<>(names);
        ranked.sort(Comparator.comparingInt(n->timings.get(n)>0?timings.get(n):Integer.MAX_VALUE));
        String best=ranked.get(0);int ms=timings.get(best);
        text(timing(ms),22,ms>0?MINT:GOLD,146,31,true);
        if(ms>0){
            text(best,12,ICE,144,22,true).setMaxLines(3);gap(6);
            if(!app.rules()&&app.index()!=app.profile.names.indexOf(best))
                primary(ranked.size()>1?"使用最快节点":"使用此节点",()->task("切换节点",()->app.choose(Profile.GROUP,best)));
            else note(app.rules()?"按配置分流，保持原策略":ranked.size()>1?"当前节点已是本次最快":"正在使用此节点");
        }else note("请检查网络或换测试站");
        compact("重新测",()->measure(names),"测其他",this::currentScreen);
        note((site==0?"example.com":"www.baidu.com")+" · HTTPS");
        if(!app.rules()&&ranked.size()>1)note("点击可用节点切换线路");
        for(String name:ranked){
            int delay=timings.get(name);
            if(delay>0&&!app.rules()){
                TextView t=button(name+"\n"+timing(delay),()->task("切换节点",()->app.choose(Profile.GROUP,name)));
                t.setMaxLines(4);
            }else note(name+" · "+timing(delay));
        }
        done();
    }
    void rate(){
        if(!app.running()||app.rules()){root();return;}
        screen("rate","下载测速");
        text(app.profile.names.get(app.index()),12,MINT,141,24,true).setMaxLines(2);
        note("从 Cloudflare 下载 1 MiB，可能使用蜂窝流量。");
        primary("开始下载",()->{
            if(!app.running()||app.reserved()){root();return;}
            screen("measure","正在下载");hero(false,false,true,"测量中",()->{});button("取消测速",this::currentScreen);
            Meter request=new Meter(app.live);meter=request;
            request.submit(()->{
                double value=0;
                try{value=request.download();}catch(IOException|RuntimeException ignored){}
                double mbps=value;
                app.main.post(()->{
                    if(meter!=request||!request.active()||isDestroyed()||isFinishing())return;
                    screen("rate","下载结果");
                    if(mbps>0){
                        text(String.format(Locale.ROOT,"%.2f",mbps),23,MINT,145,33,true);
                        note("Mbps · 1 MiB");
                        note("包含连接耗时，仅供参考");
                    }else warn("下载未完成，请检查节点或稍后重试");
                    primary("再测一次",this::rate);done();
                });
            });
        });done();
    }
    void verify(){
        screen("verify","检测连接");
        note("通过本机 HTTP 代理请求 example.com，测量完整 HTTPS 请求耗时。");
        primary("开始检测",()->task("检测连接",app::probe));done();
    }
    void address(){
        screen("address","本机代理");
        text("127.0.0.1",16,MINT,150,26,true);
        text("端口  17890",14,ICE,140,24,true);gap(4);
        note("HTTP 和 SOCKS5 共用此端口。可填入支持代理的应用。");
        note("本机其他应用也能连接此端口。不用时请停止。");done();
    }
    void system(){
        screen("system","系统代理");
        if(app.link.owns()){
            if(app.link.active()&&app.running())note("系统已采用本机 HTTP 代理");
            else warn("检测到上次留下的代理设置");
            primary("关闭并恢复",()->task("恢复设置",()->app.link.clear()?"已解除系统代理":"恢复失败，请用电脑助手恢复"));
        }else if(!app.running()){
            note("先在首页启动，再回到这里启用。默认只开放本机代理。");
            primary("回到首页",this::root);
        }else{
            String why=app.link.blocked();
            if(why!=null)warn(why);
            else{
                warn("只影响遵循系统代理的应用。若强制结束环流，可能导致断网。");
                primary("本次启用",()->task("检查系统",()->{
                    if(!app.running())return "请先启动代理";
                    String e=app.link.enable();return e==null?"系统已采用本机代理":e;
                }));
            }
        }
        note("停止时自动恢复。卸载前请确认已关闭。异常断网时，重新打开环流或用电脑助手恢复。");
        button("本机代理地址",()->go(this::address));done();
    }
    void about(){
        screen("about","环流 1.2");
        android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
        note(android.os.Build.MODEL+" · API "+Build.VERSION.SDK_INT+"\n"+dm.widthPixels+" × "+dm.heightPixels+" · "+(android.os.Process.is64Bit()?"64 位":"32 位"));
        note("转动表圈或上下滑动浏览。点击圆形按钮启动或停止。");
        note("手表可通过独立 Wi-Fi 或已联网的蜂窝网络使用，无需手机保持在线。");
        note("手动模式只使用选中节点。系统代理不覆盖所有应用，也不接管所有 UDP 流量。");
        note("可保存 6 份配置。运行中点顶部配置名切换。切换会断开旧连接。");
        note("节点测速支持批量延迟和当前节点下载。退出测速页即取消。");
        warn("HTTP 链接以明文传输，请优先用 HTTPS。");
        note("Mihomo 1.19.35 · GPLv3\nSnakeYAML Engine 2.9\nApache 2.0");
        note("订阅地址和配置由本机密钥保护。请勿共享验证码或个人配置。");
        done();
    }
}
