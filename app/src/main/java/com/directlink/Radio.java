package com.directlink;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Advertise while the foreground service lives. Scan and probe only for a visible picker. */
@SuppressWarnings("deprecation")
final class Radio implements AutoCloseable {
    static final class Peer {
        final String id,name;
        final BluetoothDevice device;
        volatile long seen=SystemClock.elapsedRealtime();
        Peer(Control.Message m,BluetoothDevice device){id=m.id;name=m.name;this.device=device;}
        String label(){return name+"  ·  "+id.substring(0,6);}
    }
    static final class Exchange {
        final Control session;
        final Control.Message msg;
        Exchange(Control s,Control.Message m){session=s;msg=m;}
    }
    final LinkService service;
    final BluetoothAdapter adapter;
    final Handler main=new Handler(Looper.getMainLooper());
    final Map<BluetoothDevice,Slot> slots=new ConcurrentHashMap<>();
    final Map<String,Peer> online=new ConcurrentHashMap<>();
    final Set<BluetoothDevice> probing=ConcurrentHashMap.newKeySet();
    final Map<BluetoothDevice,Long> lastProbe=new ConcurrentHashMap<>();
    final ExecutorService probes=Executors.newSingleThreadExecutor();
    final Set<BluetoothGatt> connections=ConcurrentHashMap.newKeySet();
    BluetoothGattServer server;
    volatile boolean closed,advertising,scanning;
    Radio(LinkService service) {
        this.service=service;
        adapter=service.getSystemService(BluetoothManager.class).getAdapter();
    }
    void start() {
        server=service.getSystemService(BluetoothManager.class).openGattServer(service,callbacks);
        BluetoothGattService g=new BluetoothGattService(Control.SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
        g.addCharacteristic(new BluetoothGattCharacteristic(Control.PIPE,
            BluetoothGattCharacteristic.PROPERTY_READ|BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_READ|BluetoothGattCharacteristic.PERMISSION_WRITE));
        if(server==null||!server.addService(g))fail("BLE service unavailable");
        main.postDelayed(()->{if(!advertising)fail("Bluetooth startup timed out");},12000);
    }
    void fail(String message){if(!closed)service.radioFailed(this,message);}
    final AdvertiseCallback adverts=new AdvertiseCallback(){
        public void onStartSuccess(AdvertiseSettings settings){
            if(closed)return;
            advertising=true;service.refresh();service.log("advertising");
        }
        public void onStartFailure(int code){fail("Bluetooth broadcast failed ("+code+")");}
    };
    static final class Slot {
        final byte[] challenge;
        final CompletableFuture<byte[]> reply=new CompletableFuture<>();
        boolean issued,used,readPending;
        Slot(String id){challenge=Control.hello(id);}
    }
    void respond(BluetoothDevice device,int request,byte[] data) {
        if(closed)return;
        try{if(!server.sendResponse(device,request,data==null?257:0,0,data))service.log("BLE response failed");}
        catch(Exception e){service.log("BLE response unavailable");}
    }
    final BluetoothGattServerCallback callbacks=new BluetoothGattServerCallback(){
        public void onServiceAdded(int result,BluetoothGattService g){
            main.post(()->{
                if(closed)return;
                try{
                    if(result!=0)throw new IOException();
                    AdvertiseSettings settings=new AdvertiseSettings.Builder().setConnectable(true)
                        .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).build();
                    AdvertiseData data=new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(Control.SERVICE)).build();
                    adapter.getBluetoothLeAdvertiser().startAdvertising(settings,data,adverts);
                }catch(Exception e){fail("BLE advertising unavailable");}
            });
        }
        public void onConnectionStateChange(BluetoothDevice d,int status,int state){
            if(state==BluetoothProfile.STATE_DISCONNECTED)slots.remove(d);
        }
        public void onCharacteristicReadRequest(BluetoothDevice d,int request,int offset,BluetoothGattCharacteristic c){
            if(closed||offset!=0||!Control.PIPE.equals(c.getUuid())||slots.size()>16){
                respond(d,request,null);return;
            }
            Slot slot=slots.computeIfAbsent(d,k->new Slot(service.id));
            synchronized(slot){
                if(!slot.used){slot.issued=true;respond(d,request,slot.challenge);return;}
                if(slot.readPending){respond(d,request,null);return;}
                slot.readPending=true;
            }
            // Delay the ATT reply until actual bind or an explicit failure, within the ATT deadline.
            slot.reply.whenComplete((data,error)->{
                if(slots.remove(d,slot))respond(d,request,data);
            });
        }
        public void onCharacteristicWriteRequest(BluetoothDevice d,int request,BluetoothGattCharacteristic c,
                boolean prepared,boolean needsResponse,int offset,byte[] value) {
            Slot slot=slots.get(d);
            try{
                if(slot==null||prepared||!needsResponse||offset!=0||!Control.PIPE.equals(c.getUuid())
                        ||value.length<57||value.length>129||closed)throw new IOException();
                Control control;
                Control.Message from;
                synchronized(slot){
                    if(slot.used||!slot.issued)throw new IOException();
                    control=new Control(service.key,slot.challenge,Arrays.copyOf(value,16),service.id);
                    from=control.open(Arrays.copyOfRange(value,16,value.length),false);
                    slot.used=true;
                }
                respond(d,request,new byte[0]);
                service.offer(control,from,slot.reply);
            }catch(Exception e){respond(d,request,null);}
        }
    };
    final ScanCallback scan=new ScanCallback(){
        public void onScanFailed(int error){scanning=false;fail("Bluetooth scan failed ("+error+")");}
        public void onScanResult(int type,ScanResult result){
            if(closed||!scanning||service.job!=null||probes.isShutdown())return;
            BluetoothDevice device=result.getDevice();
            long now=SystemClock.elapsedRealtime();
            for(Peer p:online.values())if(p.device.equals(device))p.seen=now;
            if(probing.size()>=6||now-lastProbe.getOrDefault(device,-60000L)<20000||!probing.add(device))return;
            lastProbe.put(device,now);
            probes.execute(()->{
                try{
                    if(service.job!=null||closed||!scanning)return;
                    Exchange x=request(device,null,Control.PROBE);
                    if(x.msg.mode==Control.PROBE&&!closed)online.put(x.msg.id,new Peer(x.msg,device));
                }catch(Exception e){lastProbe.put(device,SystemClock.elapsedRealtime()-14000);service.log("probe unconfirmed");}
                finally{probing.remove(device);}
            });
        }
    };
    void visibility(boolean visible){
        if(closed||visible==scanning)return;
        try{
            if(visible){
                ScanFilter filter=new ScanFilter.Builder().setServiceUuid(new ParcelUuid(Control.SERVICE)).build();
                ScanSettings settings=new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
                adapter.getBluetoothLeScanner().startScan(Collections.singletonList(filter),settings,scan);
            }else adapter.getBluetoothLeScanner().stopScan(scan);
            scanning=visible;
        }catch(Exception e){fail("Bluetooth scan unavailable");}
    }
    List<Peer> peers(){
        long now=SystemClock.elapsedRealtime();
        online.values().removeIf(p->now-p.seen>18000);
        lastProbe.values().removeIf(t->now-t>90000);
        ArrayList<Peer> list=new ArrayList<>(online.values());
        list.sort(Comparator.comparing(Peer::label));return list;
    }
    final class Client extends BluetoothGattCallback {
        final CompletableFuture<Boolean> connected=new CompletableFuture<>(),found=new CompletableFuture<>(),
            mtu=new CompletableFuture<>(),written=new CompletableFuture<>();
        final CompletableFuture<byte[]> challenge=new CompletableFuture<>(),reply=new CompletableFuture<>();
        public void onConnectionStateChange(BluetoothGatt g,int status,int state){
            if(status==0&&state==BluetoothProfile.STATE_CONNECTED)connected.complete(true);
            else if(status!=0||state==BluetoothProfile.STATE_DISCONNECTED){
                for(CompletableFuture<?> f:Arrays.asList(connected,found,mtu,written,challenge,reply))
                    f.completeExceptionally(new IOException("Disconnected"));
            }
        }
        public void onMtuChanged(BluetoothGatt g,int size,int status){mtu.complete(status==0&&size>=132);}
        public void onServicesDiscovered(BluetoothGatt g,int status){found.complete(status==0);}
        public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status){
            (challenge.isDone()?reply:challenge).complete(status==0?c.getValue():null);
        }
        public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){written.complete(status==0);}
    }
    Exchange request(BluetoothDevice device,String selected,int mode)throws Exception{
        Client cb=new Client();
        BluetoothGatt g=device.connectGatt(service,false,cb,BluetoothDevice.TRANSPORT_LE);
        if(g==null)throw new IOException();
        connections.add(g);
        try{
            if(!cb.connected.get(7,TimeUnit.SECONDS)||!g.requestMtu(185)||!cb.mtu.get(4,TimeUnit.SECONDS)
                    ||!g.discoverServices()||!cb.found.get(5,TimeUnit.SECONDS))throw new IOException();
            BluetoothGattCharacteristic c=g.getService(Control.SERVICE).getCharacteristic(Control.PIPE);
            if(!g.readCharacteristic(c))throw new IOException();
            byte[] nonce=Wire.random(16);
            Control session=new Control(service.key,cb.challenge.get(4,TimeUnit.SECONDS),nonce,selected);
            byte[] encrypted=session.seal(new Control.Message(mode,service.id,service.name),false);
            c.setValue(ByteBuffer.allocate(16+encrypted.length).put(nonce).put(encrypted).array());
            c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            if(!g.writeCharacteristic(c)||!cb.written.get(4,TimeUnit.SECONDS)||!g.readCharacteristic(c))throw new IOException();
            return new Exchange(session,session.open(cb.reply.get(mode==0?5:24,TimeUnit.SECONDS),true));
        }finally{connections.remove(g);g.disconnect();g.close();}
    }
    void disconnect(){
        for(BluetoothGatt g:connections)try{g.disconnect();}catch(Exception ignored){}
    }
    public void close(){
        closed=true;main.removeCallbacksAndMessages(null);probes.shutdownNow();disconnect();
        try{if(scanning)adapter.getBluetoothLeScanner().stopScan(scan);}catch(Exception ignored){}
        try{adapter.getBluetoothLeAdvertiser().stopAdvertising(adverts);}catch(Exception ignored){}
        try{server.close();}catch(Exception ignored){}
        online.clear();slots.clear();
    }
}
