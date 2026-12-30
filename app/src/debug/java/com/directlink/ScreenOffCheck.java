package com.directlink;

import android.content.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

/** Only in the debug APK. ADB starts a synthetic sender with the screen off.
 * Emulate just the radio path, retaining the service queue, CPU lock, TCP crypto,
 * file protocol, pending storage, acknowledgment and normal cleanup. */
public class ScreenOffCheck extends BroadcastReceiver {
    public void onReceive(Context context,Intent intent){
        LinkService service=LinkService.live;
        if(service==null||service.key==null||service.power.isInteractive()||LinkService.visible!=0)return;
        try{
            String id=Wire.hex(Wire.random(16));
            Control ctl=new Control(Wire.random(16),Control.hello(service.id),Wire.random(16),service.id);
            Control.Message msg=new Control.Message(Control.LAN,id,"CI test");
            service.reserve(new Job(service,ctl,msg,new CompletableFuture<>()){
                @Override void receive()throws Exception{
                    if(s.power.isInteractive()||LinkService.visible!=0)throw new IOException();
                    byte[] auth=control.transport(peerId);
                    InetAddress loop=InetAddress.getByName("127.0.0.1");
                    listener=new ServerSocket(0,1,loop);
                    listener.setSoTimeout(12000);
                    int port=listener.getLocalPort();
                    FutureTask<Boolean> sender=new FutureTask<>(()->{
                        try(Socket senderSocket=new Socket(loop,port)){
                            Wire.Session q=Wire.connect(senderSocket,auth,false,12000);
                            q.send(peerId);Transfer.expect(q,s.id);
                            Transfer.send(q,"DL-screen-off.bin",1000000,new ByteArrayInputStream(new byte[1000000]),n->{});
                            q.send("DONE");Transfer.expect(q,"DONE");return true;
                        }
                    });
                    new Thread(sender).start();
                    socket=listener.accept();
                    Wire.Session q=Wire.connect(socket,auth,true,12000);
                    Transfer.expect(q,peerId);q.send(s.id);
                    established(socket);phase("Receiving");receiveFiles(q);
                    if(!sender.get(12,TimeUnit.SECONDS)||s.power.isInteractive()||LinkService.visible!=0)
                        throw new IOException();
                    android.util.Log.i("DirectLinkCI","SCREEN_OFF_ACK");
                }
            });
        }catch(Exception e){android.util.Log.e("DirectLinkCI","check failed",e);}
    }
}
