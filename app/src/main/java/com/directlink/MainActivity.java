package com.directlink;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.directlink.Ui.*;

public class MainActivity extends LibraryActivity {
    static final String[] TABS={"Devices","Send","Received","History","Settings"};
    final Handler h=new Handler(Looper.getMainLooper());
    final ArrayList<Downloads.Item> selection=new ArrayList<>();
    LinearLayout root,nav,devices;
    ScrollView scroll;
    TextView line,detail,backgroundInfo;
    Button battery;
    ProgressBar bar;
    String listKey="",selectedId;
    Job submitted;
    int tab;
    boolean saving,loading;
    public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().setNavigationBarColor(CARD);
        LinearLayout frame=column(this);frame.setBackgroundColor(BG);
        scroll=new ScrollView(this);root=column(this);
        root.setPadding(d(this,20),d(this,26),d(this,20),d(this,32));scroll.addView(root);
        frame.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav=new LinearLayout(this);nav.setBackgroundColor(CARD);
        nav.setPadding(0,d(this,12),0,d(this,12));frame.addView(nav);
        setContentView(frame);
        page(this instanceof ShareActivity?1:getIntent().getBooleanExtra("setup",false)?4:Config.paired(this)?0:4);
        if(this instanceof ShareActivity)nav.setVisibility(View.GONE);
    }
    protected void onResume(){
        super.onResume();LinkService.show(true);
        if(Config.enabled(this)&&LinkService.live==null)enable();
        if(tab==2)load();
        if(tab==4)updateBackground();
        listKey="";
        h.post(pulse);
    }
    protected void onPause(){super.onPause();LinkService.show(false);h.removeCallbacks(pulse);}
    void enable(){
        try{Config.start(this);}catch(Exception e){toast(this,"Open Android app settings and allow background use.");}
    }
    void page(int index){
        tab=index;listKey="";root.removeAllViews();nav.removeAllViews();scroll.scrollTo(0,0);
        int[] icons={R.drawable.devices,R.drawable.send,R.drawable.received,R.drawable.history,R.drawable.settings};
        for(int k=0;k<TABS.length;k++){
            int dest=k;
            LinearLayout cell=column(this);cell.setGravity(Gravity.CENTER);
            ImageView icon=new ImageView(this);icon.setImageResource(icons[k]);icon.setColorFilter(k==tab?ACCENT:MUTED);
            if(k==tab)icon.setBackground(shape(this,0xff1c4648,18,0));
            cell.addView(icon,d(this,50),d(this,32));icon.setPadding(0,d(this,5),0,d(this,5));
            cell.addView(text(this,TABS[k],11,k==tab?ACCENT:MUTED,k==tab));
            cell.setOnClickListener(v->page(dest));nav.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        }
        add(root,tag(this,"DIRECTLINK    /    1.0 RC5"),0);
        add(root,title(this,TABS[index],32),6);
        if(tab==2){library(root);return;}
        if(tab==3){
            add(root,caption(this,Config.p(this).getString("history","No transfers yet.")),18);
            add(root,button(this,"Clear history",false,()->{Config.p(this).edit().remove("history").apply();page(3);}),16);return;
        }
        if(tab==4){settings();return;}
        LinearLayout hero=hero(this);
        line=title(this,"",19);detail=caption(this,"");
        add(hero,line,0);add(hero,detail,8);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(1000);
        styleProgress(bar);add(hero,bar,14);
        add(root,hero,20);
        devices=column(this);add(root,devices,8);update();
    }
    final Runnable pulse=new Runnable(){public void run(){if(tab<=1)update();h.postDelayed(this,400);}};
    void update(){
        LinkService s=LinkService.live;
        Job j=s==null?null:s.job;
        Radio radio=s==null?null:s.radio;
        List<DeskLink.Desktop> pcs=s==null||s.desktop==null?Collections.emptyList():s.desktop.list();
        List<Radio.Peer> peers=radio==null?Collections.emptyList():radio.peers();
        bar.setVisibility(j==null?View.GONE:View.VISIBLE);
        if(j!=null){
            line.setText(j.phase+"\n"+j.peer);
            detail.setText(j.transport+(j.established>0?"  ·  setup "+(j.established-j.started)+" ms":"")+"\n"+j.file+"\n"+j.stats());
            bar.setIndeterminate(j.size<=0);
            if(j.size>0)bar.setProgress((int)(j.bytes*1000/j.size));
        }else{
            line.setText(LinkService.state);
            detail.setText(LinkService.last.isEmpty()?Config.name(this)+"  ·  "+Config.id(this).substring(0,6)
                +"\n"+(Config.p(this).getBoolean("lan",false)?"Shared Wi-Fi":"Wi-Fi Direct"):LinkService.last);
        }
        OfflinePc offline=s==null?null:s.offline;
        String key=tab+"/"+j+"/"+LinkService.state+"/"+selection.size()+"/"+loading+"/"+LinkService.last;
        if(s!=null)key+="/"+(s.desktop!=null)+"/"+s.offlineError;
        if(offline!=null)key+="/"+offline.instructions;
        for(DeskLink.Desktop pc:pcs)key+=pc.id+pc.name;
        for(Radio.Peer p:peers)key+=p.id+p.name+p.device.getAddress();
        if(key.equals(listKey))return;
        listKey=key;devices.removeAllViews();
        if(j!=null){
            add(devices,button(this,"Cancel transfer",false,()->j.cancel("Canceled")),8);return;
        }
        if(!Config.enabled(this)||Config.missing(this).length>0){
            add(devices,button(this,"Set up DirectLink",true,()->startActivity(new Intent(this,MainActivity.class).putExtra("setup",true))),12);
            if(!(this instanceof ShareActivity))devices.getChildAt(0).setOnClickListener(v->page(4));return;
        }
        if(tab==1&&submitted!=null&&submitted.count==selection.size()&&!selection.isEmpty()){
            add(devices,button(this,"Done",true,()->{
                submitted=null;selection.clear();
                if(this instanceof ShareActivity)finish();else page(0);
            }),14);
            return;
        }
        if(s!=null&&s.desktop!=null&&(tab==0||offline!=null||!selection.isEmpty())){
            if(offline==null){
                add(devices,button(this,"Manual PC connection",false,s::toggleOffline),12);
                if(!s.offlineError.isEmpty())add(devices,caption(this,s.offlineError),8);
            }else{
                if(offline!=null)return;
        if(pcs.isEmpty())add(devices,title(this,offline.instructions,16),14);
                else add(devices,caption(this,"Computer connected · Wi-Fi Direct"),10);
                add(devices,button(this,"Stop offline network",false,s::toggleOffline),10);
            }
        }
        if(tab==0&&offline==null&&!exempt()){
            add(devices,button(this,"Allow screen-off reception",false,this::allowBackground),12);
            add(devices,caption(this,"Optional · Android may limit reception during deep sleep. Allowing it can use more battery."),6);
        }
        if(tab==1){
            if(loading){add(devices,caption(this,"Reading file details…"),16);return;}
            if(!selection.isEmpty()){
                String summary=selection.get(0).name+(selection.size()>1?"  + "+(selection.size()-1)+" more":"");
                add(devices,title(this,summary,16),14);
            }
            if(!(this instanceof ShareActivity))add(devices,button(this,selection.isEmpty()?"Choose files":"Change files",selection.isEmpty(),this::pick),12);
            if(selection.isEmpty())return;
        }
        section(devices,tab==0?"Your devices":"Send to");
        for(DeskLink.Desktop pc:pcs)add(devices,button(this,"PC   ·   "+pc.label(),tab==1,()->{
            if(tab==0){selectedId=pc.id;pick();}
            else sendPC(pc.id);
        }),10);
        if(offline!=null)return;
        if(pcs.isEmpty())add(devices,caption(this,"On Windows, click Find phones and choose this phone. Keep Wi-Fi and Bluetooth on. No router needed."),10);
        if(peers.isEmpty()&&pcs.isEmpty())add(devices,caption(this,"Looking for devices with the same password. Check Bluetooth and the receiver notification."),10);
        for(Radio.Peer p:peers)add(devices,button(this,p.label(),tab==1,()->{
            if(tab==0){selectedId=p.id;pick();}
            else send(p);
        }),10);
        add(devices,button(this,"Refresh discovery",false,()->{
            try{startForegroundService(new Intent(this,LinkService.class).setAction("retry"));}
            catch(Exception e){toast(this,"Restart the receiver from Settings.");}
        }),18);
        if(this instanceof ShareActivity)add(devices,button(this,"Done",false,this::finish),10);
    }
    void sendPC(String id){
        LinkService service=LinkService.live;
        DeskLink.Desktop pc=service==null||service.desktop==null?null:service.desktop.peers.get(id);
        if(pc==null||selection.isEmpty()){toast(this,"Computer offline. Try again.");return;}
        Job next=new Job(service,pc,null,selection);
        if(service.reserve(next))submitted=next;
        else toast(this,"Another transfer is active.");
        update();
    }
    void send(Radio.Peer peer){
        LinkService service=LinkService.live;
        if(service==null||service.radio==null||selection.isEmpty()||!service.radio.online.containsKey(peer.id)){
            toast(this,"Device offline. Refresh and try again.");return;
        }
        Job next=new Job(service,peer,selection);
        if(!service.reserve(next))toast(this,"Another transfer is active.");
        else submitted=next;
        update();
    }
    void pick(){
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),51);
    }
    static void addClip(Intent i,Set<Uri> out){
        if(i.getClipData()!=null)for(int n=0;n<i.getClipData().getItemCount();n++){
            Uri u=i.getClipData().getItemAt(n).getUri();if(u!=null)out.add(u);
        }
    }
    void select(Set<Uri> incoming){
        if(incoming.isEmpty()){toast(this,"No files selected.");return;}
        String auto=selectedId;selectedId=null;loading=true;submitted=null;selection.clear();page(1);
        new Thread(()->{
            ArrayList<Downloads.Item> parsed=new ArrayList<>();
            try{for(Uri uri:incoming)parsed.add(new Downloads.Item(this,uri));}
            catch(Exception e){parsed.clear();}
            runOnUiThread(()->{
                if(isDestroyed())return;
                loading=false;selection.addAll(parsed);listKey="";
                if(parsed.isEmpty()){toast(this,"Unable to read the selection.");return;}
                if(tab==1)update();
                LinkService s=LinkService.live;
                if(auto!=null&&tab==1&&s!=null&&s.desktop!=null&&s.desktop.peers.containsKey(auto))sendPC(auto);
                else if(auto!=null&&tab==1&&s!=null&&s.radio!=null){
                    Radio.Peer p=s.radio.online.get(auto);if(p!=null)send(p);
                }
            });
        }).start();
    }
    protected void onActivityResult(int code,int result,Intent i){
        super.onActivityResult(code,result,i);
        if(code==51&&result==RESULT_OK&&i!=null){
            LinkedHashSet<Uri> set=new LinkedHashSet<>();
            if(i.getData()!=null)set.add(i.getData());addClip(i,set);select(set);
        }else if(code==51)selectedId=null;
    }
    void setting(String key,String label){
        Switch sw=new Switch(this);sw.setText(label);sw.setTextColor(FG);sw.setMinHeight(d(this,52));
        sw.setChecked(Config.p(this).getBoolean(key,false));
        sw.setOnCheckedChangeListener((v,on)->Config.p(this).edit().putBoolean(key,on).apply());
        add(root,sw,4);
    }
    void settings(){
        add(root,caption(this,"Use one long, unique password across all your devices. Anyone with it can send you files."),10);
        EditText name=new EditText(this),pw=new EditText(this);
        styleInput(name);styleInput(pw);name.setSingleLine();name.setText(Config.name(this));
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        pw.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);pw.setSaveEnabled(false);
        pw.setHint(Config.paired(this)?"Leave blank to keep password":"Pairing password · 8–128 characters");
        add(root,name,14);add(root,pw,10);
        add(root,button(this,"Save and enable receiver",true,()->{
            if(saving)return;
            if(LinkService.live!=null&&LinkService.live.job!=null){toast(this,"Finish the transfer first.");return;}
            String n=name.getText().toString().trim(),password=pw.getText().toString();
            if(n.isEmpty()||((!Config.paired(this)||!password.isEmpty())&&(password.trim().isEmpty()||password.length()<8||password.length()>128))){
                toast(this,"Enter a device name and a password of 8–128 characters.");return;
            }
            saving=true;pw.setText("");toast(this,"Saving pairing…");
            new Thread(()->{
                try{
                    if(!password.isEmpty())Config.save(this,Wire.unhex(PairPassword.derive(password)));
                    Config.p(this).edit().putBoolean("enabled",true).putString("name",n).commit();
                    runOnUiThread(()->{saving=false;stopService(new Intent(this,LinkService.class));permissions();});
                }catch(Exception e){runOnUiThread(()->{saving=false;toast(this,"Could not save the pairing key.");});}
            }).start();
        }),12);
        if(Config.enabled(this))add(root,button(this,"Stop receiver",false,()->{
            Config.p(this).edit().putBoolean("enabled",false).apply();
            stopService(new Intent(this,LinkService.class));page(4);
        }),8);
        section(root,"Screen-off reception");
        backgroundInfo=caption(this,"");
        add(root,backgroundInfo,8);
        battery=button(this,"Allow screen-off reception",true,this::allowBackground);
        add(root,battery,12);
        updateBackground();
        if("HONOR".equalsIgnoreCase(Build.MANUFACTURER)||"HONOR".equalsIgnoreCase(Build.BRAND))
            add(root,caption(this,"Honor · Settings → App launch → DirectLink 1.0 RC5 → Manage manually. Turn on Auto-launch, Secondary launch and Run in background."),10);
        add(root,button(this,"Android app settings",false,()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))),14);
        section(root,"Connection");
        setting("manualPC","Require manual start for computer Wi-Fi Direct");
        add(root,caption(this,"By default, a computer with your pairing password can start a temporary Wi-Fi Direct network while the receiver is on. This can interrupt Wi-Fi."),6);
        setting("chooser","Android Wi-Fi approval on sender");
        setting("autoBand","Let Android choose the band");
        setting("lan","Send over existing shared Wi-Fi only");
        add(root,caption(this,"Default · Wi-Fi Direct, preferably 5 GHz. Android may ask the sender to approve Wi-Fi if direct joining fails. Enable approval to use it first. Shared Wi-Fi mode skips group creation."),8);
        add(root,button(this,"Diagnostics",false,this::diagnostics),8);
    }
    boolean exempt(){
        return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    }
    void updateBackground(){
        if(backgroundInfo==null||battery==null)return;
        boolean allowed=exempt();
        String receiver=Config.enabled(this)?(LinkService.live==null?"Starting receiver":LinkService.state):"Receiver disabled";
        String limits=getSystemService(ActivityManager.class).isBackgroundRestricted()?
            "Android restricts background activity. Check Android app settings.":
            (allowed?"Battery exemption granted.":"Android may limit reception in deep sleep. Allowing background use may increase battery drain.");
        backgroundInfo.setText(receiver+"\n"+limits+"\nKeep Bluetooth and Wi-Fi on. You can lock the screen.");
        battery.setVisibility(allowed?View.GONE:View.VISIBLE);
    }
    void allowBackground(){
        try{
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:"+getPackageName())));
        }catch(Exception unavailable){
            try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
            catch(Exception ignored){toast(this,"Open App info → Battery → Unrestricted.");}
        }
    }
    void permissions(){
        List<String> missing=new ArrayList<>(Arrays.asList(Config.missing(this)));
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=0)
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        if(!missing.isEmpty())requestPermissions(missing.toArray(new String[0]),17);
        else{enable();page(0);}
    }
    public void onRequestPermissionsResult(int r,String[] p,int[] grants){
        super.onRequestPermissionsResult(r,p,grants);
        if(Config.missing(this).length==0){enable();page(0);}
        else toast(this,"Allow Nearby devices in Android app settings.");
    }
    void diagnostics(){
        String report="DirectLink 1.0 RC5 · API "+Build.VERSION.SDK_INT+" · "+Build.MANUFACTURER
            +"\nBattery exemption "+getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
            +"\nPermissions missing "+Config.missing(this).length+"\n"+Config.p(this).getString("events","");
        new AlertDialog.Builder(this).setTitle("Connection events").setMessage(report)
            .setPositiveButton("Export",(d,w)->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT,report),"Export diagnostics")))
            .setNegativeButton("Close",null).show();
    }
}
