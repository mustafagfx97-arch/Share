package com.directlink;

import android.content.*;

public class Boot extends BroadcastReceiver {
    public void onReceive(Context c,Intent i){
        if(Config.enabled(c))try{Config.start(c);}
        catch(Exception e){Config.record(c,"events","Android blocked automatic start",10000);}
    }
}
