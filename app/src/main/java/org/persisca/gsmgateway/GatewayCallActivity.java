package org.persisca.gsmgateway;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.telecom.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Handset call console: separate from the setup/dialer screen, independent of LAN and root. */
public final class GatewayCallActivity extends Activity {
    private static final int BG=0xff101b20,INK=0xfff5f8f6,MUTED=0xffb7c8c8,SURFACE=0xff26383d,GREEN=0xff16844b,RED=0xffc93642;
    private final Handler main=new Handler(Looper.getMainLooper());
    private TextView title,number,state,avatar,route;private LinearLayout controls,keys;
    private Call shown;private String signature="";private boolean keypad;
    private final Runnable tick=new Runnable(){public void run(){refresh();if(!isFinishing())main.postDelayed(this,350);}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);setShowWhenLocked(true);setTurnScreenOn(true);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);getWindow().getDecorView().setSystemUiVisibility(0);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setGravity(Gravity.CENTER_HORIZONTAL);root.setPadding(dp(24),dp(24),dp(24),dp(24));scroll.addView(root);setContentView(scroll);
        if(Build.VERSION.SDK_INT>=35){
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(24)+bars.left,dp(24)+bars.top,dp(24)+bars.right,dp(24)+bars.bottom);return insets;
            });
            root.requestApplyInsets();
        }
        TextView tag=text("CELLULAR  /  SIM",12,MUTED);tag.setLetterSpacing(.15f);root.addView(tag);
        state=text("",17,MUTED);state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);state.setPadding(0,dp(18),0,dp(16));root.addView(state);
        avatar=text("",44,INK);avatar.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));avatar.setBackground(shape(0xff304c4d,90));
        root.addView(avatar,new LinearLayout.LayoutParams(dp(104),dp(104)));
        title=text("",32,INK);title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));title.setMaxLines(2);title.setPadding(0,dp(18),0,dp(3));root.addView(title);
        number=text("",16,MUTED);number.setTextDirection(View.TEXT_DIRECTION_LTR);root.addView(number);
        route=text("",13,MUTED);route.setPadding(0,dp(16),0,dp(8));root.addView(route);
        View space=new View(this);root.addView(space,new LinearLayout.LayoutParams(1,dp(24),1));
        controls=new LinearLayout(this);controls.setOrientation(1);controls.setGravity(Gravity.CENTER);root.addView(controls,new LinearLayout.LayoutParams(-1,-2));
        keys=new LinearLayout(this);keys.setOrientation(1);root.addView(keys,new LinearLayout.LayoutParams(-1,-2));
        handle(getIntent());
    }
    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String value,int size,int color){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER);return v;}
    private void handle(Intent i){if(i!=null){String token=i.getStringExtra("callToken"),action=i.getStringExtra("callAction");i.removeExtra("callToken");i.removeExtra("callAction");if(action!=null)try{GatewayInCallService.action(token,action);}catch(Exception e){toast("Call control unavailable");}}}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i);signature="";refresh();}
    @Override protected void onResume(){super.onResume();signature="";main.removeCallbacks(tick);main.post(tick);}
    @Override protected void onPause(){main.removeCallbacks(tick);super.onPause();}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void safe(Runnable r){try{r.run();}catch(Exception e){toast("Call control unavailable");}signature="";refresh();}
    private LinearLayout row(LinearLayout parent){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER);r.setOrientation(0);parent.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;}
    private void action(LinearLayout row,int glyph,String label,int color,Runnable click){
        LinearLayout group=new LinearLayout(this);group.setOrientation(1);group.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(0,-2,1);gp.setMargins(dp(4),dp(8),dp(4),dp(8));row.addView(group,gp);
        ImageButton b=new ImageButton(this);b.setImageResource(glyph);b.setScaleType(ImageView.ScaleType.FIT_CENTER);b.setPadding(dp(23),dp(23),dp(23),dp(23));b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),shape(color,44),null));b.setContentDescription(label);group.addView(b,new LinearLayout.LayoutParams(dp(76),dp(76)));
        TextView t=text(label,14,INK);t.setPadding(0,dp(8),0,dp(4));group.addView(t);
        b.setOnClickListener(v->safe(click));
    }
    private void refresh(){
        Call c=GatewayInCallService.selected();if(c==null){finish();return;}
        int s=c.getState();boolean bridged=CellularController.bridged(c),ring=s==Call.STATE_RINGING;
        if(shown!=c){shown=c;keypad=false;signature="";}
        String name=GatewayInCallService.name(c),num=GatewayInCallService.number(c);
        title.setText(name);number.setText(num.equals(name)?"":num);number.setVisibility(num.isEmpty()||num.equals(name)?View.GONE:View.VISIBLE);
        avatar.setText(name.equals(num)||name.equals("Private number")||name.equals("Unknown caller")?"☎":new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.ROOT));
        String status=ring?"Incoming call":s==Call.STATE_ACTIVE?"Connected":s==Call.STATE_HOLDING?"On hold":"Calling…";
        if(s==Call.STATE_ACTIVE&&c.getDetails().getConnectTimeMillis()>0){long sec=Math.max(0,(System.currentTimeMillis()-c.getDetails().getConnectTimeMillis())/1000);status=String.format(Locale.ROOT,"%02d:%02d",sec/60,sec%60);}
        state.setText(status);route.setText(ring?"Answer on this phone":bridged?"iPhone bridge · audio controlled by Gateway":"Handset audio");
        CallAudioState audio=GatewayInCallService.audio();
        boolean muted=audio!=null&&audio.isMuted(),speaker=audio!=null&&audio.getRoute()==CallAudioState.ROUTE_SPEAKER;
        String key=System.identityHashCode(c)+":"+s+":"+bridged+":"+muted+":"+speaker+":"+keypad;
        if(key.equals(signature))return;signature=key;controls.removeAllViews();keys.removeAllViews();
        if(ring){LinearLayout r=row(controls);action(r,R.drawable.ic_call_end,"Decline",RED,()->GatewayInCallService.perform(c,"decline"));action(r,R.drawable.ic_phone_notification,"Answer",GREEN,()->GatewayInCallService.perform(c,"answer"));return;}
        if(!bridged&&s==Call.STATE_ACTIVE){
            LinearLayout r=row(controls);action(r,muted?R.drawable.ic_call_mute:R.drawable.ic_call_mic,muted?"Unmute":"Mute",muted?GREEN:SURFACE,()->GatewayInCallService.mute(!muted));
            action(r,R.drawable.ic_call_speaker,"Speaker",speaker?GREEN:SURFACE,()->GatewayInCallService.speaker(!speaker));
            action(r,R.drawable.ic_call_keypad,"Keypad",keypad?GREEN:SURFACE,()->keypad=!keypad);
            if(keypad)for(String line:new String[]{"123","456","789","*0#"}){LinearLayout k=row(keys);for(char digit:line.toCharArray()){Button b=new Button(this);b.setText(String.valueOf(digit));b.setTextSize(22);b.setTextColor(INK);b.setBackground(shape(SURFACE,12));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));k.addView(b,lp);b.setOnClickListener(v->safe(()->{if(CellularController.owns(c)&&c.getState()==Call.STATE_ACTIVE){c.playDtmfTone(digit);main.postDelayed(()->{try{c.stopDtmfTone();}catch(Exception ignored){}},180);}}));}}
        }
        LinearLayout end=row(controls);action(end,R.drawable.ic_call_end,"End call",RED,()->GatewayInCallService.perform(c,"end"));
    }
}
