package org.persisca.gsmgateway;

import android.content.Context;
import android.content.SharedPreferences;

/** Fixed labels only, committed before native steps so a fatal abort leaves evidence. */
final class CrashTrace {
    private final SharedPreferences prefs;
    CrashTrace(Context c){prefs=c.getSharedPreferences("rtc-stage-v1",Context.MODE_PRIVATE);}
    String previous(){return prefs.getString("stage","");}
    void stage(String stage){prefs.edit().putString("stage",stage).commit();}
    void clear(){prefs.edit().remove("stage").commit();}
}
