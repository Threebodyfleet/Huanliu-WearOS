package cn.huanliu.watch;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Proportional, scrollable layout. The bezel and crown generate AXIS_SCROLL. */
abstract class Face extends Activity {
    static final int MINT=0xff73f3d4, ICE=0xffeaf6f6, DARK=0xff0b2927,
            SECOND=0xff9cb2b6, PANEL=0xff172326, GOLD=0xffffbe7a, PALE=0xff54b5ae, RED=0xffff918a;
    float unit,fontScale,density;
    boolean compactScreen;
    LinearLayout stack;
    ScrollView view;
    String page="";
    final ArrayDeque<Runnable> history=new ArrayDeque<>();
    Runnable current;
    Receive receiver;
    int px(float n){return Math.round(n*unit);}
    int font(float n){return px(n*fontScale);}
    int touch(float n){return Math.max(px(n),Math.round(41*density));}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
        density=dm.density;
        float diameter=Math.min(dm.widthPixels,dm.heightPixels);
        compactScreen=diameter/density<205;
        unit=diameter/200f;
        // Scale labels with the user's font preference, with headroom for the curved edges.
        fontScale=Math.max(.9f,Math.min(1.32f,getResources().getConfiguration().fontScale));
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::back);
    }
    abstract void home();
    void cancelReceive(){
        if(receiver!=null){receiver.close();receiver=null;}
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    @Override protected void onDestroy(){cancelReceive();super.onDestroy();}
    void root(){history.clear();current=this::home;home();}
    void go(Runnable r){if(current!=null)history.push(current);current=r;r.run();}
    void replace(Runnable r){current=r;r.run();}
    void back(){
        if(page.equals("home")){finish();return;}
        if(history.isEmpty()){root();return;}
        current=history.pop();current.run();
    }
    @Override public void onBackPressed(){back();}
    void screen(String p,String title){
        cancelReceive();
        page=p;
        view=new ScrollView(this);
        view.setBackgroundColor(Color.BLACK);
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);view.setVerticalScrollBarEnabled(false);
        view.setFocusable(true);view.setFocusableInTouchMode(true);
        stack=new LinearLayout(this);stack.setOrientation(LinearLayout.VERTICAL);
        stack.setGravity(Gravity.CENTER_HORIZONTAL);
        stack.setPadding(0,px(p.equals("home")?8:compactScreen?18:16),0,px(56));
        view.addView(stack,new ScrollView.LayoutParams(-1,-2));
        setContentView(view);view.requestFocus();
        if(title!=null){
            TextView h=text(title,15,ICE,117,24,true);h.setMaxLines(2);gap(4);
        }
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_SCROLL&&view!=null){
            float a=e.getAxisValue(MotionEvent.AXIS_SCROLL);
            if(a==0)a=e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if(a!=0){
                float change=-a*ViewConfiguration.get(this).getScaledVerticalScrollFactor();
                float distance=Math.min(px(65),Math.max(px(3),Math.abs(change)));
                view.scrollBy(0,Math.round(Math.copySign(distance,change)));return true;
            }
        }
        return super.dispatchGenericMotionEvent(e);
    }
    @Override public boolean onKeyDown(int code,KeyEvent event){
        if(view!=null&&!(getCurrentFocus() instanceof EditText)
                &&(code==KeyEvent.KEYCODE_DPAD_UP||code==KeyEvent.KEYCODE_DPAD_DOWN)){
            view.scrollBy(0,px(code==KeyEvent.KEYCODE_DPAD_UP?-32:32));return true;
        }
        return super.onKeyDown(code,event);
    }
    void gap(float n){stack.addView(new Space(this),new LinearLayout.LayoutParams(1,px(n)));}
    TextView text(String s,float size,int color,float width,float minHeight,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,font(size));
        t.setTypeface(Typeface.create("sans-serif-medium",bold?Typeface.BOLD:Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);t.setIncludeFontPadding(false);
        t.setMinHeight(px(minHeight));t.setLineSpacing(px(1),1f);
        t.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);t.setEllipsize(TextUtils.TruncateAt.END);
        stack.addView(t,new LinearLayout.LayoutParams(px(width),-2));return t;
    }
    void note(String s){text(s,11.6f,SECOND,143,20,false);gap(7);}
    void warn(String s){text(s,11.5f,GOLD,140,20,false);gap(7);}
    Drawable pill(int color){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(px(20));
        return new RippleDrawable(ColorStateList.valueOf(0x4088dacc),g,null);
    }
    TextView chip(String s,int bg,int fg,Runnable action){
        TextView t=text(s,13,fg,compactScreen?155:158,40,true);
        t.setMinHeight(touch(40));
        t.setPadding(px(10),px(6),px(10),px(6));t.setMaxLines(fontScale>1.15f?3:2);
        t.setBackground(pill(bg));t.setOnClickListener(v->action.run());
        t.setFocusable(true);gap(5);return t;
    }
    TextView button(String s,Runnable action){return chip(s,PANEL,ICE,action);}
    TextView primary(String s,Runnable action){return chip(s,MINT,DARK,action);}
    void done(){gap(4);chip("返回",0xff10191c,SECOND,this::back);}
    void info(String title,String message){
        screen("info",title);
        text(message,13f,ICE,141,48,false);gap(9);
        primary("回到首页",this::root);done();
    }
    void say(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void hero(boolean active,boolean plus,boolean wait,String caption,Runnable action){
        View v=new Dial(this,active,plus,wait);v.setContentDescription(caption);
        v.setFocusable(true);v.setOnClickListener(t->{v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);action.run();});
        // Keep the selected route above the lower arc when the system font is enlarged.
        float dial=86f-Math.max(0,fontScale-1)*47f;
        stack.addView(v,new LinearLayout.LayoutParams(px(91),px(dial)));
    }
    static final class Dial extends View{
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final boolean active,add,wait;
        Dial(Context c,boolean on,boolean plus,boolean busy){super(c);active=on;add=plus;wait=busy;}
        void stroke(int color,float width){
            paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(width);
        }
        void fill(int c){paint.setStyle(Paint.Style.FILL);paint.setColor(c);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            c.translate(getWidth()/2f,getHeight()/2f);float sc=getHeight()/86f;c.scale(sc,sc);
            int accent=wait?GOLD:MINT;
            for(int i=0;i<48;i++){
                boolean major=i%6==0;
                stroke(major?PALE:0xff244043,major?1.4f:1f);
                c.drawLine(0,-41,0,major?-38:-39.7f,paint);c.rotate(7.5f);
            }
            stroke(0xff143135,2.8f);c.drawCircle(0,0,34.8f,paint);
            stroke(accent,2.8f);
            if(wait){c.save();c.rotate((SystemClock.uptimeMillis()%1450)*360f/1450f);c.drawArc(-34.8f,-34.8f,34.8f,34.8f,-90,122,false,paint);c.restore();postInvalidateOnAnimation();}
            else{
                c.drawArc(-34.8f,-34.8f,34.8f,34.8f,10,active?332:222,false,paint);
                c.save();c.rotate(active?342:232);fill(GOLD);c.drawCircle(34.8f,0,2.7f,paint);c.restore();
            }
            fill(isPressed()?0xff54b5ae:active?MINT:DARK);c.drawCircle(0,0,29,paint);
            stroke(active?DARK:accent,3.4f);
            if(add){c.drawLine(0,-10,0,10,paint);c.drawLine(-10,0,10,0,paint);}
            else{c.drawArc(-12,-10,12,14,-54,288,false,paint);c.drawLine(0,-13,0,0,paint);}
        }
    }
}
