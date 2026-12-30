package com.directlink;

import android.net.wifi.WifiManager;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Service-owned, single-flight transaction. A retry never replays file bytes automatically. */
class Job implements Runnable {
    final LinkService s;
    final String peer,peerId;
    final Radio.Peer recipient;
    DeskLink.Desktop computer;
    Wire.Session incomingPC;
    Job(LinkService s,DeskLink.Desktop pc,Wire.Session incoming,List<Downloads.Item> items){
        this.s=s;computer=pc;peer=pc.label();peerId=pc.id;incomingPC=incoming;
        files=items==null?null:new ArrayList<>(items);
        recipient=null;mode=Control.LAN;answer=null;
        if(incoming!=null)socket=pc.registration;
    }
    void desktop()throws Exception{
        transport=computer.direct?"Wi-Fi Direct · PC":"Local Wi-Fi · PC";
        hint="Computer unavailable. Check Wi-Fi and the desktop receiver.";
        if(incomingPC!=null){
            established(socket);phase("Receiving from computer");
            incomingPC.send("READY");receiveFiles(incomingPC);
        }else if(computer.direct){
            socket=computer.registration;
            phase("Waiting for computer");
            Wire.Session q=computer.upload.get(12,TimeUnit.SECONDS);
            established(socket);sendFiles(q);
        }else{
            phase("Verifying computer");socket=new Socket();
            DeskWire.Channel link=s.desktop.connect(socket,peerId,computer.ip,"PUSH");
            hint="Computer busy or offline. Retry in a moment.";
            Transfer.expect(link.wire,"READY");established(socket);sendFiles(link.wire);
        }
    }
    final List<Downloads.Item> files;
    final CompletableFuture<byte[]> answer;
    final int mode;
    final long started=now();
    volatile Control control;
    volatile String phase="Contacting device",transport="",file="",failure="",hint="Check Bluetooth and the pairing password.";
    volatile long active=started,established,startFile,bytes,size=-1,endFile;
    volatile int count;
    volatile boolean connected;
    volatile Socket socket;
    volatile ServerSocket listener;
    volatile WifiPath path;
    volatile Thread thread;
    volatile InputStream source;
    private PowerManager.WakeLock cpu;
    void keepAwake(){
        if(cpu==null){
            cpu=s.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"DirectLink:transfer");
            cpu.setReferenceCounted(false);
        }
        cpu.acquire(60*60*1000L);
    }

    Job(LinkService s,Radio.Peer recipient,List<Downloads.Item> files){
        this.s=s;this.recipient=recipient;this.files=new ArrayList<>(files);
        peer=recipient.label();peerId=recipient.id;answer=null;
        mode=Config.p(s).getBoolean("lan",false)?Control.LAN:Control.DIRECT;
    }
    Job(LinkService s,Control c,Control.Message m,CompletableFuture<byte[]> a){
        this.s=s;control=c;peerId=m.id;peer=m.name+"  ·  "+m.id.substring(0,6);
        answer=a;recipient=null;files=null;mode=m.mode;
    }
    static long now(){return SystemClock.elapsedRealtime();}
    static void close(Closeable c){if(c!=null)try{c.close();}catch(Exception ignored){}}
    void cancel(String why){
        failure=why;
        Thread t=thread;if(t!=null)t.interrupt();
        Radio r=s.radio;if(r!=null&&!connected)r.disconnect();
        new Thread(()->{close(listener);close(socket);close(source);},"Cancel transfer").start();
    }
    void check()throws IOException{if(!failure.isEmpty()||s.stopped)throw new IOException();}
    void phase(String stage)throws IOException{
        check();phase=stage;active=now();s.log(stage);s.status(stage);
    }
    void start(String name,long expected){
        file=name;size=expected;bytes=0;endFile=0;startFile=active=now();
    }
    void progress(long n)throws IOException{check();bytes=n;active=now();}
    String percent(){return size>0?Math.min(100,bytes*100/size)+"%":"";}
    String stats(){
        if(startFile==0)return "";
        long ms=Math.max(1,(endFile==0?now():endFile)-startFile);
        double rate=bytes/(1000.0*ms);
        return String.format(Locale.US,"%s   %.2f MB   ·   %.2f MB/s",percent(),bytes/1e6,rate)
            +(size>bytes&&rate>0?"   ·   "+(long)Math.ceil((size-bytes)/1e6/rate)+" s left":"");
    }
    void confirmed(){
        endFile=now();count++;
        s.log("confirmed bytes="+bytes+" elapsed_ms="+(endFile-startFile));
        Config.record(s,"history",(files==null?"Received  ":"Sent  ")+file+"\n"+peer+" · "+transport+"\n"+stats(),32000);
    }
    void route(WifiPath.Route r){
        transport=mode==Control.LAN?"Local Wi-Fi":"Wi-Fi Direct";
        if(r.mhz>0)transport+=String.format(Locale.US," · %.2f GHz",r.mhz/1000.0);
        s.log("route "+transport+" interface="+r.iface.replaceAll("[^a-zA-Z0-9_.-]",""));
    }
    void established(Socket sock)throws Exception{
        check();connected=true;established=active=now();sock.setSoTimeout(75000);
        s.log("authenticated setup_ms="+(established-started));
        hint="Connection interrupted. Check free space and retry unconfirmed files.";
    }
    void send()throws Exception{
        if(!s.wifi()){failure="Turn on Wi-Fi and retry.";check();}
        Radio.Exchange x=null;
        for(int attempt=0;attempt<2;attempt++){
            phase(attempt==0?"Contacting receiver":"Reconnecting to receiver");
            try{x=s.radio.request(recipient.device,peerId,mode);break;}
            catch(Exception e){s.log("control failed "+e.getClass().getSimpleName());check();}
        }
        if(x==null)throw new IOException();
        Control.Message msg=x.msg;
        if(msg.mode!=mode){
            failure=msg.mode==Control.BUSY?"Receiver busy. Retry when it finishes.":
                msg.mode==Control.NO_WIFI?"Turn on Wi-Fi on the receiver.":
                mode==Control.LAN?"No Wi-Fi route. Turn off shared Wi-Fi mode.":
                "Receiver could not host. Close other groups or try automatic band.";
            check();
        }
        control=x.session;
        InetAddress dest=InetAddress.getByAddress(msg.address);
        path=new WifiPath(s,control);
        WifiPath.Route r;
        if(mode==Control.LAN){
            phase("Checking shared Wi-Fi");
            hint="Use the same Wi-Fi or turn off shared Wi-Fi mode.";
            r=path.lan(dest);
        }else if(Config.p(s).getBoolean("chooser",false)){
            phase("Approve the Android Wi-Fi connection");
            hint="Wi-Fi request declined or unavailable. Check Wi-Fi and Location.";
            r=path.systemJoin(dest);
        }else{
            phase("Joining receiver’s Wi-Fi Direct group");
            hint="Could not join. Try Android Wi-Fi approval in Settings.";
            try{r=path.direct(false,msg.mhz);}
            catch(Exception e){
                check();
                if(LinkService.visible==0)throw e;
                path.close();
                phase("Direct join failed · Approve Android Wi-Fi");
                path=new WifiPath(s,control);
                hint="Could not join. Check Wi-Fi and Location or use shared Wi-Fi.";
                r=path.systemJoin(dest);
            }
        }
        route(r);
        if(!r.accepts(dest))throw new IOException();
        phase("Verifying receiver");
        hint="Wi-Fi connected but receiver unreachable. Retry or change network mode.";
        for(int attempt=0;attempt<3;attempt++){
            check();socket=new Socket();socket.setSendBufferSize(1024*1024);
            if(r.network!=null)r.network.bindSocket(socket);
            socket.bind(new InetSocketAddress(r.ip,0));
            try{socket.connect(new InetSocketAddress(dest,msg.port),4000);break;}
            catch(IOException e){close(socket);if(attempt==2)throw e;}
        }
        r.verify(socket);
        Wire.Session q=Wire.connect(socket,control.transport(s.id),false,8000);
        q.send(s.id);Transfer.expect(q,peerId);established(socket);
        sendFiles(q);
    }
    void sendFiles(Wire.Session q)throws Exception{
        for(Downloads.Item item:files){
            phase("Sending "+(count+1)+" of "+files.size());
            start(item.name,item.size);
            try(InputStream in=s.getContentResolver().openInputStream(item.uri)){
                source=in;if(in==null)throw new IOException();
                Transfer.send(q,item.name,item.size,in,this::progress);confirmed();
            }finally{source=null;}
        }
        q.send("DONE");Transfer.expect(q,"DONE");
    }
    void receive()throws Exception{
        path=new WifiPath(s,control);
        boolean lan=mode==Control.LAN;
        phase(lan?"Checking local Wi-Fi":"Creating Wi-Fi Direct group");
        hint=lan?"Connect to the same Wi-Fi.":"Cannot host. Close other Wi-Fi Direct groups or try automatic band.";
        WifiPath.Route r=lan?path.lan(null):path.direct(true,0);
        route(r);check();
        listener=new ServerSocket();
        listener.setReceiveBufferSize(1024*1024);
        listener.bind(new InetSocketAddress(r.ip,0),4);
        phase("Ready for selected sender");
        hint="Sender did not connect. Check Wi-Fi approval on sender.";
        answer.complete(control.seal(new Control.Message(mode,s.id,s.name,r.ip.getAddress(),listener.getLocalPort(),r.mhz),true));
        long deadline=now()+85000;
        Wire.Session q=null;
        while(now()<deadline){
            check();listener.setSoTimeout((int)Math.max(1,deadline-now()));socket=listener.accept();
            try{
                r.verify(socket);
                Wire.Session candidate=Wire.connect(socket,control.transport(peerId),true,6000);
                Transfer.expect(candidate,peerId);candidate.send(s.id);q=candidate;break;
            }catch(Exception e){close(socket);s.log("incoming socket rejected");}
        }
        if(q==null)throw new IOException();
        close(listener);established(socket);phase("Receiving");
        receiveFiles(q);
    }
    void receiveFiles(Wire.Session q)throws Exception{
        while(Transfer.receive(q,(name,expected)->{
            check();start(name,expected);return new Downloads(s,name,expected);
        },this::progress))confirmed();
    }
    public void run(){
        thread=Thread.currentThread();

        WifiManager.WifiLock wifi=s.getSystemService(WifiManager.class).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"DirectLink:transfer");
        boolean success=false;
        try{
            check();if(cpu==null)keepAwake();wifi.acquire();
            if(computer!=null)desktop();else if(recipient==null)receive();else send();
            success=true;
        }catch(Exception e){
            s.log("failed "+phase+" "+e.getClass().getSimpleName());
            if(answer!=null&&!answer.isDone())try{
                answer.complete(control.seal(new Control.Message(Control.ERROR,s.id,s.name),true));
            }catch(Exception ignored){answer.completeExceptionally(e);}
        }finally{
            thread=null;close(source);close(socket);close(listener);
            if(path!=null)path.close();
            if(wifi.isHeld())wifi.release();
            if(cpu!=null&&cpu.isHeld())cpu.release();
            String result=success?count+" confirmed · "+transport+" · setup "+(established-started)+" ms":
                (failure.isEmpty()?hint:failure)+" · "+count+" confirmed";
            s.finish(this,peer+"\n"+result);
        }
    }
}
