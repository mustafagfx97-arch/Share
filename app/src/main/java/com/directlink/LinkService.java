package com.directlink;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.net.wifi.WifiManager;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;

public class LinkService extends Service {
    static volatile LinkService live;
    static volatile String state="Receiver off";
    static volatile String last="";
    static int visible;
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    volatile Radio radio;
    volatile DeskLink desktop;
    volatile OfflinePc offline;
    volatile String offlineError="";
    synchronized void toggleOffline(){
        if(job!=null||stopped||desktop==null)return;
        offlineError="";
        if(offline!=null){offline.close();return;}
        if(!wifi()){offlineError="Turn on Wi-Fi first. No router needed.";return;}
        offline=new OfflinePc(this);offline.start();
    }
    volatile Job job;
    volatile boolean stopped;
    byte[] key;
    String id,name;
    int retries;
    PowerManager power;
    int loadAttempts;
    boolean reloadWhenIdle;
    public IBinder onBind(Intent i){return null;}
    void log(String event){Config.record(this,"events",event,10000);}
    Notification notice(String line){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,"link").setSmallIcon(R.drawable.ic_link)
            .setContentTitle("DirectLink").setContentText(line).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE);
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if(job!=null)b.addAction(new Notification.Action.Builder(null,"Cancel",PendingIntent.getService(this,2,
                new Intent(this,LinkService.class).setAction("cancel"),PendingIntent.FLAG_IMMUTABLE)).build());
        return b.build();
    }
    void status(String s){
        if(stopped)return;
        state=s;
        try{getSystemService(NotificationManager.class).notify(10,notice(s));}catch(Exception ignored){}
    }
    final BroadcastReceiver changes=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){
            if(stopped||key==null)return;
            String action=i.getAction();
            if(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED.equals(action)||Intent.ACTION_SCREEN_ON.equals(action)
                    ||Intent.ACTION_SCREEN_OFF.equals(action)||PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(action)){
                log("interactive="+power.isInteractive()+" idle="+power.isDeviceIdleMode());
                if(job==null){
                    if(radio==null&&bt()&&!main.hasCallbacks(retry))reset();
                    else if(radio!=null){radio.visibility(visible>0);refresh();}
                }
                return;
            }
            Job active=job;
            if(!wifi()&&offline!=null)offline.close();
            if(!wifi()&&active!=null)active.cancel("Wi-Fi disconnected. Turn it on and retry.");
            if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())){
                if(!bt()&&active!=null&&active.computer==null&&!active.connected)active.cancel("Bluetooth disconnected during setup.");
                reset();
            }else if(job==null)refresh();
        }
    };
    public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("link","Device connection",NotificationManager.IMPORTANCE_LOW));
        power=getSystemService(PowerManager.class);
        startForeground(10,notice("Starting receiver"),android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        live=this;state="Starting receiver";
        IntentFilter f=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);
        f.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(changes,f,Context.RECEIVER_EXPORTED);
        else registerReceiver(changes,f);
        loadPairing();
    }
    void loadPairing(){
        if(stopped)return;
        worker.execute(()->{
            try{
                Downloads.recover(this);
                byte[] loaded=Config.load(this);
                main.post(()->{
                    if(stopped)return;
                    key=loaded;id=Config.id(this);name=Config.name(this);
                    log("service started");
                    desktop=new DeskLink(this);desktop.start();
                    reset();main.post(health);
                });
            }catch(Exception e){
                main.post(()->{
                    if(stopped)return;
                    log("startup "+e.getClass().getSimpleName());
                    if(loadAttempts++<3){
                        status("Waiting for Android to unlock pairing");
                        main.postDelayed(this::loadPairing,5000L*loadAttempts);
                    }else status("Enter your pairing password in Settings.");
                });
            }
        });
    }
    public int onStartCommand(Intent i,int flags,int startId){
        if(!Config.enabled(this)){stopSelf();return START_NOT_STICKY;}
        if(i!=null&&"cancel".equals(i.getAction())){Job j=job;if(j!=null)j.cancel("Canceled");}
        else if(i!=null&&"retry".equals(i.getAction())&&job==null){reset();if(desktop!=null)desktop.refresh();}
        return START_STICKY;
    }
    boolean bt(){
        try{return getSystemService(BluetoothManager.class).getAdapter().isEnabled();}
        catch(Exception e){return false;}
    }
    boolean wifi(){return getSystemService(WifiManager.class).isWifiEnabled();}
    void refresh(){
        if(job!=null||stopped)return;
        if(offline!=null)status("Offline PC · Wi-Fi Direct");
        else if(Config.missing(this).length>0)status("Allow Nearby devices in Settings");
        else if(!bt())status("Bluetooth off · PC uses Wi-Fi");
        else if(!wifi())status("Turn on Wi-Fi to transfer");
        else if(radio!=null&&radio.advertising){
            if(!radio.scanning)status("Receiver on · Retrying discovery");
            else if(power.isDeviceIdleMode()&&!power.isIgnoringBatteryOptimizations(getPackageName()))
                status("Android idle · Reception may be delayed");
            else status("Ready to receive · Background on");
        }
    }
    final Runnable retry=this::reset;
    void reset(){
        if(stopped||key==null)return;
        main.removeCallbacks(retry);
        if(job!=null){reloadWhenIdle=true;return;}
        Radio old=radio;radio=null;
        if(old!=null)old.close();
        if(Config.missing(this).length!=0||!bt()){refresh();return;}
        status("Starting Bluetooth");
        try{radio=new Radio(this);radio.start();radio.visibility(visible>0);}
        catch(Exception e){radioFailed(radio,"Bluetooth unavailable");}
    }
    void radioFailed(Radio source,String reason){
        main.post(()->{
            if(stopped||source!=radio)return;
            if(job!=null){reloadWhenIdle=true;log(reason);return;}
            radio=null;if(source!=null)source.close();
            log(reason);status(reason+" · Retrying");
            main.removeCallbacks(retry);
            main.postDelayed(retry,Math.min(60000,5000L<<Math.min(4,retries++)));
        });
    }
    final Runnable health=new Runnable(){
        public void run(){
            if(stopped)return;
            if(radio!=null&&radio.advertising){
                retries=0;radio.prune();radio.visibility(visible>0);
                if(job==null&&(!wifi()||!bt()))refresh();
            }else if(radio==null&&bt()&&!main.hasCallbacks(retry)&&Config.missing(LinkService.this).length==0)reset();
            Job current=job;
            if(current!=null){
                if(SystemClock.elapsedRealtime()-current.active>90000)current.cancel("Transfer timed out. Retry.");
                else status(current.phase+" · "+current.percent());
            }
            main.postDelayed(this,current!=null?2500:30000);
        }
    };
    static void show(boolean show){
        visible=Math.max(0,visible+(show?1:-1));
        LinkService s=live;if(s!=null&&s.radio!=null)s.radio.visibility(visible>0);
        if(show&&s!=null&&s.desktop!=null)s.desktop.refresh();
    }
    synchronized boolean reserve(Job j){
        if(job!=null||stopped||(offline!=null&&(j.computer==null||!j.computer.direct)))return false;
        if(j.files==null){
            j.keepAwake();
            log("authenticated offer interactive="+power.isInteractive()+" idle="+power.isDeviceIdleMode());
        }
        last="";job=j;
        main.removeCallbacks(health);main.postDelayed(health,2500);
        worker.execute(j);return true;
    }
    synchronized void finish(Job j,String summary){
        if(job!=j)return;
        last=summary;job=null;
        Config.record(this,"history",summary,32000);
        main.post(()->{
            if(stopped)return;
            if(desktop!=null)desktop.refresh();
            if(reloadWhenIdle){reloadWhenIdle=false;reset();return;}
            refresh();
            if(radio!=null){radio.lastProbe.clear();radio.visibility(visible>0);}
        });
    }
    // Called only after an authenticated GATT request. The reply is deferred until bind.
    synchronized void offerComputer(Control control,Control.Message from,CompletableFuture<byte[]> answer){
        try{
            int mode=Control.BUSY;
            if(Config.p(this).getBoolean("manualPC",false))mode=Control.UNAVAILABLE;
            else if(!wifi())mode=Control.NO_WIFI;
            else if(!stopped&&desktop!=null&&job==null&&offline==null){
                OfflinePc pending=new OfflinePc(this);
                pending.prepare(control,from.id,answer);
                offlineError="";offline=pending;pending.start();return;
            }
            answer.complete(control.seal(new Control.Message(mode,id,name),true));
        }catch(Exception e){answer.completeExceptionally(e);}
    }
    void offer(Control control,Control.Message from,CompletableFuture<byte[]> answer){
        try{
            if(from.mode==Control.PC){
                main.post(()->offerComputer(control,from,answer));return;
            }
            int mode=Control.PROBE;
            if(from.mode!=Control.PROBE){
                if(!wifi())mode=Control.NO_WIFI;
                else{
                    Job inbound=new Job(this,control,from,answer);
                    if(reserve(inbound))return;
                    mode=Control.BUSY;
                }
            }
            answer.complete(control.seal(new Control.Message(mode,id,name),true));
        }catch(Exception e){answer.completeExceptionally(e);}
    }
    public void onTaskRemoved(Intent root){
        log("task removed · receiver retained");
        super.onTaskRemoved(root);
    }
    public void onDestroy(){
        stopped=true;
        if(live==this){live=null;state="Receiver off";}
        main.removeCallbacksAndMessages(null);
        unregisterReceiver(changes);
        Job j=job;if(j!=null)j.cancel("Receiver stopped");
        if(offline!=null)offline.close();
        if(desktop!=null)desktop.close();
        if(radio!=null)radio.close();
        worker.shutdownNow();log("service stopped");super.onDestroy();
    }
}
