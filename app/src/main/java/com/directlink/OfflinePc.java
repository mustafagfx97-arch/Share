package com.directlink;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** One temporary autonomous Wi-Fi Direct group, owned by the connected-device service. */
final class OfflinePc implements AutoCloseable {
    final LinkService service;
    final WifiPath path;
    final DeskLink desk;
    final Set<Socket> waiting=ConcurrentHashMap.newKeySet();
    volatile boolean closed;
    volatile String instructions="Creating a temporary Wi-Fi network…";
    volatile ServerSocket server;
    volatile WifiPath.Route route;
    OfflinePc(LinkService s){
        service=s;desk=s.desktop;path=new WifiPath(s,null);
        path.ssid="DIRECT-DL-"+Wire.hex(Wire.random(4));
        path.offlinePassword=Wire.hex(Wire.random(6));
    }
    private String selected;
    private CompletableFuture<byte[]> answer;
    private Control invitation;
    private android.os.PowerManager.WakeLock wake;
    private volatile long lastUse;
    void prepare(Control c,String expected,CompletableFuture<byte[]> response)throws Exception{
        selected=expected;invitation=c;answer=response;
        path.ssid=c.ssid();path.offlinePassword=c.pass();
        wake=service.power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"DirectLink:pcSetup");
        wake.setReferenceCounted(false);wake.acquire(55000);
    }
    void releaseWake(){
        if(wake!=null&&wake.isHeld())wake.release();
    }
    void start(){
        for(DeskLink.Desktop pc:desk.peers.values())Job.close(pc.registration);
        desk.peers.clear();
        service.refresh();
        new Thread(this::run,"Offline PC").start();
    }
    void run(){
        String failure="Cannot create Wi-Fi Direct. Close other hotspots, enable Location and try automatic band in Settings.";
        try{
            route=path.direct(true,0);
            failure="Offline network ended. Start it again.";
            try(ServerSocket listener=new ServerSocket()){
                server=listener;
                listener.setReuseAddress(true);
                listener.setReceiveBufferSize(1048576);
                listener.bind(new InetSocketAddress(route.ip,DeskWire.OFFLINE),4);
                listener.setSoTimeout(4000);
                if(closed)return;
                if(invitation!=null){
                    instructions="Connecting to the selected computer automatically…";
                    lastUse=Job.now();
                    answer.complete(invitation.seal(new Control.Message(Control.PC,service.id,service.name,
                        route.ip.getAddress(),DeskWire.OFFLINE,route.mhz),true));
                }else{
                    instructions="Join this network from Windows Wi-Fi\n\n"+path.ssid+"\nWi-Fi password    "+path.offlinePassword+
                    "\n\nStay connected without internet. Click Connect offline on the PC. Keep your usual DirectLink pairing password.";
                }
                service.log("offline group ready MHz="+route.mhz);
                while(!closed){
                    Socket socket;
                    try{socket=listener.accept();}
                    catch(SocketTimeoutException tick){
                        if(selected!=null){
                            if(service.job!=null||!desk.peers.isEmpty())lastUse=Job.now();
                            else if(Job.now()-lastUse>65000){
                                failure="Computer disconnected. Use Find phones on Windows to reconnect.";break;
                            }
                        }
                        NetworkInterface nic=NetworkInterface.getByName(route.iface);
                        if(nic==null||!nic.isUp()||!Collections.list(nic.getInetAddresses()).contains(route.ip))break;
                        continue;
                    }
                    try{
                        route.verify(socket);
                        if(closed||waiting.size()>=4)throw new IOException();
                        waiting.add(socket);
                        desk.clients.execute(()->handle(socket));
                    }catch(Exception e){waiting.remove(socket);Job.close(socket);}
                }
            }
        }catch(Exception e){if(!closed)service.log("offline network "+e.getClass().getSimpleName());}
        finally{
            if(answer!=null&&!answer.isDone())try{
                answer.complete(invitation.seal(new Control.Message(Control.ERROR,service.id,service.name),true));
            }catch(Exception e){answer.completeExceptionally(e);}
            String message=failure;
            service.main.post(()->{if(!closed){service.offlineError=message;close();}});
        }
    }
    void handle(Socket socket){
        boolean handed=false;
        DeskLink.Desktop pc=null;
        try{
            if(closed)return;
            String id=DeskWire.identify(socket,service.key);
            if(id.equals(service.id)||(selected!=null&&!selected.equals(id)))return;
            DeskWire.Channel link=new DeskWire.Channel(socket,service.key,id,service.id,service.name,"DUPLEX");
            DeskLink.Desktop dest=new DeskLink.Desktop(id,link.name,socket.getInetAddress(),socket);
            dest.direct=true;
            if(closed||desk.peers.putIfAbsent(id,dest)!=null)return;
            pc=dest;
            lastUse=Job.now();
            releaseWake();
            service.log("offline PC authenticated");
            boolean receive=link.offlineOffer(service.id,()->{
                Job j=service.job;
                return j!=null&&j.computer==dest&&j.files!=null;
            });
            route.verify(socket);
            if(receive){
                if(!closed&&service.reserve(new Job(service,dest,link.wire,null)))handed=true;
                else link.wire.send("BUSY");
            }else{
                Job j=service.job;
                if(!closed&&j!=null&&j.computer==dest&&j.files!=null)handed=dest.upload.complete(link.wire);
            }
        }catch(Exception e){if(!closed)service.log("offline PC disconnected "+e.getClass().getSimpleName());}
        finally{
            if(pc!=null){
                lastUse=Job.now();desk.peers.remove(pc.id,pc);
                if(!handed)pc.upload.completeExceptionally(new IOException());
            }
            waiting.remove(socket);
            if(!handed)Job.close(socket);
        }
    }
    public void close(){
        if(closed)return;
        closed=true;releaseWake();
        Job.close(server);
        for(Socket s:waiting)Job.close(s);
        path.close();
        if(service.offline==this)service.offline=null;
        if(!service.stopped){service.refresh();desk.refresh();}
    }
}
