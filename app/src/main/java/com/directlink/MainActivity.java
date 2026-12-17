package com.directlink;
import android.app.*;import android.content.*;import android.content.pm.*;import android.os.*;import android.provider.Settings;import android.view.*;import android.widget.*;import android.net.Uri;import java.util.*;
public class MainActivity extends Activity {
 LinearLayout root,devices;TextView state;EditText name,key;Handler h=new Handler(Looper.getMainLooper());boolean shown=false;
 static int dp(Context c,int n){return Ui.d(c,n);}
 static TextView text(Context c,String s,int size){return Ui.text(c,s,size,Ui.FG,false);}
 static Button button(Context c,String s,Runnable r){return Ui.button(c,s,false,r);}
 public void onCreate(Bundle b){super.onCreate(b);root=Ui.screen(this);Ui.add(root,Ui.tag(this,"DIRECTLINK  /  08"),0);Ui.add(root,Ui.title(this,"DirectLink",36),6);Ui.add(root,Ui.caption(this,"Private discovery. Wi-Fi Direct transfers."),4);
 LinearLayout hero=Ui.hero(this);Ui.add(hero,Ui.tag(this,"CONNECTION"),0);state=Ui.title(this,"Connecting…",24);Ui.add(hero,state,9);devices=Ui.column(this);Ui.add(hero,devices,10);Ui.add(root,hero,18);
 Ui.add(root,Ui.button(this,"↗  Send files",true,()->startActivity(new Intent(this,LocalSendActivity.class).setAction(Intent.ACTION_VIEW))),18);Ui.add(root,Ui.button(this,"↓  Received files",false,()->startActivity(new Intent(this,FilesActivity.class))),9);Ui.add(root,Ui.button(this,"▣  Send an app",false,this::apps),9);Ui.add(root,Ui.button(this,"Connect phone",false,()->startActivity(new Intent(this,DirectActivity.class))),16);Ui.add(root,Ui.button(this,"Settings",false,this::setup),9);
 if(Config.enabled(this)){try{Config.start(this);ensurePermission();}catch(Exception ignored){}}else setup();if(getIntent().getBooleanExtra("setup",false)&&Config.enabled(this))setup();}
 void setup(){
  final boolean saved=Config.enabled(this);
  LinearLayout panel=Ui.column(this);panel.setPadding(Ui.d(this,20),0,Ui.d(this,20),0);
  Ui.add(panel,Ui.caption(this,"Choose one password and enter it on all your devices. Case-sensitive. No IP address or long pairing key."),4);
  Ui.add(panel,Ui.caption(this,"Device name"),12);name=new EditText(this);name.setSingleLine(true);name.setText(Config.name(this));Ui.styleInput(name);Ui.add(panel,name,6);
  Ui.add(panel,Ui.caption(this,"Your pairing password (8+ characters)"),12);key=new EditText(this);key.setSingleLine(true);key.setInputType(129);key.setHint(saved?"Enter new password or leave unchanged":"Choose your password");Ui.styleInput(key);Ui.add(panel,key,6);shown=false;
  Ui.add(panel,Ui.button(this,"Show / hide password",false,()->{shown=!shown;key.setInputType(shown?145:129);key.setSelection(key.length());}),7);
  Ui.add(panel,Ui.caption(this,"Use a unique, memorable password. Avoid common passwords or your account passwords."),8);
  Ui.add(panel,Ui.button(this,"Battery settings",false,()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))),10);
  ScrollView scroll=new ScrollView(this);scroll.addView(panel);
  AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Pair your devices").setView(scroll).setPositiveButton("Save & connect",null).setNegativeButton("Close",null).create();
  dlg.setOnShowListener(v->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
    String password=key.getText().toString(),n=name.getText().toString().trim();
    if(n.isEmpty()||n.length()>40){Ui.toast(this,"Enter a device name (1–40 characters)");return;}
    if((!saved||!password.isEmpty())&&(password.length()<PairPassword.MIN||password.length()>PairPassword.MAX||password.trim().isEmpty())){Ui.toast(this,"Choose a password of 8–128 characters");return;}
    Button save=dlg.getButton(AlertDialog.BUTTON_POSITIVE);save.setEnabled(false);save.setText("Connecting…");dlg.setCancelable(false);dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
    new Thread(()->{try{
      String derived=password.isEmpty()&&saved?Config.key(this):PairPassword.derive(password);
      h.post(()->{if(isFinishing()||isDestroyed())return;try{
        boolean changed=!derived.equals(Config.key(this));
        if(changed){Config.p(this).edit().remove("peers").remove("p2p_peer_address").remove("p2p_peer_id").apply();Config.shortcuts(this);}
        Config.p(this).edit().putString("key",derived).putString("name",n).putBoolean("enabled",true).apply();
        if(NearLink.instance!=null)NearLink.instance.restart();Config.start(this);ensurePermission();refresh();key.setText("");dlg.dismiss();
      }catch(Exception e){save.setEnabled(true);save.setText("Save & connect");dlg.setCancelable(true);dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);Ui.toast(this,String.valueOf(e.getMessage()));}});
    }catch(Exception e){h.post(()->{if(isFinishing()||isDestroyed())return;save.setEnabled(true);save.setText("Save & connect");dlg.setCancelable(true);dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);Ui.toast(this,String.valueOf(e.getMessage()));});}}).start();
  }));dlg.show();
 }
 void ensurePermission(){String[] missing=NearLink.missing(this);if(missing.length>0){requestPermissions(missing,22);return;}if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED&&!Config.p(this).getBoolean("asked_notifications",false)){Config.p(this).edit().putBoolean("asked_notifications",true).apply();requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);}}
 public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==22&&NearLink.missing(this).length==0){if(NearLink.instance!=null)NearLink.instance.restart();ensurePermission();}}
 void apps(){List<ResolveInfo> list=getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0);ArrayList<ApplicationInfo> apps=new ArrayList<>();HashSet<String> seen=new HashSet<>();for(ResolveInfo r:list)if(seen.add(r.activityInfo.packageName))apps.add(r.activityInfo.applicationInfo);apps.sort(Comparator.comparing(a->a.loadLabel(getPackageManager()).toString().toLowerCase(Locale.ROOT)));String[] labels=new String[apps.size()];for(int j=0;j<labels.length;j++)labels[j]=apps.get(j).loadLabel(getPackageManager()).toString();new AlertDialog.Builder(this).setTitle("Choose installed application").setItems(labels,(d,j)->{ApplicationInfo a=apps.get(j);if(a.splitSourceDirs!=null&&a.splitSourceDirs.length>0){new AlertDialog.Builder(this).setMessage("This app uses split APKs. Sending its base APK alone would not install correctly; split export is not supported in this version.").setPositiveButton("OK",null).show();return;}startActivity(new Intent(this,LocalSendActivity.class).setAction(Intent.ACTION_VIEW).putExtra("apkPackage",a.packageName));}).show();}
 void refresh(){List<NearLink.Device> list=NearLink.devices();state.setText(!Config.enabled(this)?"Not set up":list.isEmpty()?"Not connected":"● "+list.size()+" connected");devices.removeAllViews();if(list.isEmpty())Ui.add(devices,Ui.caption(this,NearLink.state),0);for(NearLink.Device d:list)Ui.add(devices,Ui.text(this,"●  "+d.name,16,Ui.ACCENT,true),7);}
 Runnable tick=new Runnable(){public void run(){refresh();h.postDelayed(this,2000);}};protected void onResume(){super.onResume();Config.shortcuts(this);h.post(tick);}protected void onPause(){h.removeCallbacks(tick);super.onPause();}
}
