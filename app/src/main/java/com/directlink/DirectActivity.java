package com.directlink;
import android.app.*;import android.content.*;import android.os.*;import android.widget.*;
public class DirectActivity extends Activity {
 TextView state;Handler h=new Handler(Looper.getMainLooper());
 public void onCreate(Bundle b){super.onCreate(b);LinearLayout root=Ui.screen(this);Ui.add(root,Ui.button(this,"‹  Back",false,this::finish),0);Ui.add(root,Ui.title(this,"Connection",32),20);state=Ui.title(this,"Searching nearby",22);Ui.add(root,state,14);Ui.add(root,Ui.caption(this,"All devices need the same pairing password, Wi-Fi, Bluetooth, and Google Play services. No IP or router configuration."),12);Ui.add(root,Ui.button(this,"Allow permissions / reconnect",true,this::connect),18);Ui.add(root,Ui.button(this,"Pairing settings",false,()->startActivity(new Intent(this,MainActivity.class).putExtra("setup",true))),8);connect();}
 void connect(){String[] missing=NearLink.missing(this);if(missing.length>0){requestPermissions(missing,21);return;}if(!Config.enabled(this)){startActivity(new Intent(this,MainActivity.class).putExtra("setup",true));return;}Config.start(this);if(NearLink.instance!=null&&!NearLink.ready())NearLink.instance.restart();}
 public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==21&&NearLink.missing(this).length==0)connect();}
 Runnable tick=new Runnable(){public void run(){state.setText(NearLink.ready()?"● "+NearLink.devices().size()+" devices connected":NearLink.state);h.postDelayed(this,1000);}};protected void onResume(){super.onResume();h.post(tick);}protected void onPause(){h.removeCallbacks(tick);super.onPause();}
}
