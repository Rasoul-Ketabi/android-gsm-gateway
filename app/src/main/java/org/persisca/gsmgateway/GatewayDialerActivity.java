package org.persisca.gsmgateway;
import android.app.Activity;
import android.os.*;
import android.content.Intent;
import android.net.Uri;
import android.telecom.*;
import android.widget.*;
/** Minimal local handset dialer for the optional test role. */
public final class GatewayDialerActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private LinearLayout calls;private EditText number;
    private String previous="";
    private final Runnable tick=new Runnable(){public void run(){render();main.postDelayed(this,500);}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,36,24,24);
        ScrollView scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
        TextView title=new TextView(this);title.setText("Phone");title.setTextSize(22);root.addView(title);
        number=new EditText(this);number.setInputType(android.text.InputType.TYPE_CLASS_PHONE);root.addView(number);readIntent(getIntent());
        Button dial=new Button(this);dial.setText("DIAL ON HANDSET");root.addView(dial);dial.setOnClickListener(v->{
            try{String n=number.getText().toString().trim();if(n.isEmpty())return;
                getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel",n,null),new Bundle());
            }catch(Exception e){Toast.makeText(this,"Call unavailable",Toast.LENGTH_LONG).show();}
        });
        calls=new LinearLayout(this);calls.setOrientation(1);root.addView(calls);
    }
    private void readIntent(Intent i){if(i!=null&&Intent.ACTION_DIAL.equals(i.getAction())&&i.getData()!=null&&"tel".equals(i.getData().getScheme()))number.setText(i.getData().getSchemeSpecificPart());}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);readIntent(i);}
    @Override protected void onResume(){super.onResume();previous="";main.post(tick);}
    @Override protected void onPause(){main.removeCallbacks(tick);super.onPause();}
    private void button(String text,Runnable action){Button b=new Button(this);b.setText(text);calls.addView(b);b.setOnClickListener(v->{try{action.run();}catch(Exception e){Toast.makeText(this,"Call control failed",Toast.LENGTH_SHORT).show();}});}
    private void render(){
        java.util.List<Call> list=CellularController.snapshot();String key=""+list.size();for(Call c:list)key+=":"+System.identityHashCode(c)+":"+c.getState();if(key.equals(previous))return;previous=key;calls.removeAllViews();
        if(!list.isEmpty())button("OPEN CALL SCREEN",()->startActivity(new Intent(this,GatewayCallActivity.class)));
        for(Call c:list){TextView t=new TextView(this);int s=c.getState();t.setText(s==Call.STATE_RINGING?"Incoming cellular call":s==Call.STATE_ACTIVE?"Active cellular call":"Cellular call");calls.addView(t);
            if(s==Call.STATE_RINGING){button("ANSWER",()->CellularController.localAnswer(c));button("REJECT",()->c.reject(false,null));}else if(s!=Call.STATE_DISCONNECTED)button("HANG UP",c::disconnect);}
    }
}
