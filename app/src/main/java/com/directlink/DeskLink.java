package com.directlink;

import android.net.*;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Wi-Fi-only desktop discovery. The phone opens both TCP connections. */
final class DeskLink implements AutoCloseable {
    static final class Desktop {
        final String id,name;
        final InetAddress ip;
        final Socket registration;
        final CompletableFuture<Wire.Session> upload=new CompletableFuture<>();
        boolean direct;
        Desktop(String id,String name,InetAddress ip,Socket socket){
            this.id=id;this.name=name;this.ip=ip;this.registration=socket;
        }
        String label(){return name+"  ·  "+id.substring(0,6);}
    }
    final LinkService service;
    final ConnectivityManager cm;
    final ConcurrentHashMap<String,Desktop> peers=new ConcurrentHashMap<>();
    final Set<String> trying=ConcurrentHashMap.newKeySet();
    final ScheduledExecutorService scanner=Executors.newSingleThreadScheduledExecutor();
    final ExecutorService clients=Executors.newFixedThreadPool(6);
    volatile boolean stopped;
    volatile DatagramSocket discovery;
    volatile long last;
    final ConnectivityManager.NetworkCallback changes=new ConnectivityManager.NetworkCallback(){
        public void onAvailable(Network n){refresh();}
        public void onLinkPropertiesChanged(Network n,LinkProperties p){refresh();}
        public void onLost(Network n){
            if(service.job==null)for(Desktop d:peers.values())if(!d.direct)Job.close(d.registration);
            refresh();
        }
    };
    DeskLink(LinkService service){
        this.service=service;cm=service.getSystemService(ConnectivityManager.class);
    }
    void start(){
        try{cm.registerNetworkCallback(new NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),changes);}
        catch(Exception e){service.log("Wi-Fi callback unavailable");}
        scanner.scheduleWithFixedDelay(this::scan,0,12,TimeUnit.SECONDS);
    }
    void refresh(){
        if(!stopped)try{scanner.execute(this::scan);}catch(RejectedExecutionException ignored){}
    }
    List<Desktop> list(){
        ArrayList<Desktop> out=new ArrayList<>(peers.values());
        out.sort(Comparator.comparing(Desktop::label));return out;
    }
    void scan(){
        long now=SystemClock.elapsedRealtime();
        if(stopped||service.offline!=null||service.job!=null||(last>0&&now-last<1800))return;
        last=now;
        try(WifiPath check=new WifiPath(service,null)){
            WifiPath.Route route=check.lan(null);
            if(route.prefix<1||route.prefix>30)return;
            byte[] broad=route.ip.getAddress();
            for(int i=route.prefix;i<32;i++)broad[i/8]|=128>>(i%8);
            try(DatagramSocket udp=new DatagramSocket(null)){
                discovery=udp;
                route.network.bindSocket(udp);
                udp.setBroadcast(true);
                udp.bind(new InetSocketAddress(route.ip,0));
                byte[] nonce=Wire.random(16),buf=DeskWire.query(service.key,nonce);
                Set<InetAddress> targets=new HashSet<>();
                targets.add(InetAddress.getByAddress(broad));
                targets.add(InetAddress.getByName("255.255.255.255"));
                for(InetAddress target:targets)try{udp.send(new DatagramPacket(buf,buf.length,target,DeskWire.PORT));}catch(IOException ignored){}
                long deadline=SystemClock.elapsedRealtime()+1200;
                while(!stopped&&SystemClock.elapsedRealtime()<deadline){
                    udp.setSoTimeout((int)Math.max(1,deadline-SystemClock.elapsedRealtime()));
                    DatagramPacket packet=new DatagramPacket(new byte[128],128);
                    try{udp.receive(packet);}catch(SocketTimeoutException done){break;}
                    InetAddress ip=packet.getAddress();
                    if(packet.getPort()!=DeskWire.PORT||!route.accepts(ip)||packet.getLength()!=70)continue;
                    try{
                        String id=DeskWire.verify(service.key,nonce,Arrays.copyOf(packet.getData(),70));
                        if(stopped||id.equals(service.id)||peers.containsKey(id)||trying.size()>=6||!trying.add(id))continue;
                        clients.execute(()->register(id,ip));
                    }catch(Exception ignored){}
                }
            }finally{discovery=null;}
        }catch(Exception ignored){/* No usable Wi-Fi. The next network event rechecks it. */}
    }
    DeskWire.Channel connect(Socket socket,String id,InetAddress ip,String mode)throws Exception{
        if(stopped)throw new IOException();
        try(WifiPath check=new WifiPath(service,null)){
            WifiPath.Route route=check.lan(ip);
            route.network.bindSocket(socket);
            socket.setSendBufferSize(1048576);socket.setReceiveBufferSize(1048576);
            socket.bind(new InetSocketAddress(route.ip,0));
            socket.connect(new InetSocketAddress(ip,DeskWire.PORT),4500);
            route.verify(socket);
            return new DeskWire.Channel(socket,service.key,id,service.id,service.name,mode);
        }
    }
    void register(String id,InetAddress ip){
        Socket socket=new Socket();Desktop pc=null;boolean transferred=false;
        try{
            DeskWire.Channel link=connect(socket,id,ip,"LISTEN");
            pc=new Desktop(id,link.name,ip,socket);
            if(stopped||service.offline!=null||peers.putIfAbsent(id,pc)!=null)return;
            service.log("computer connected");
            link.awaitOffer(service.id);
            if(!stopped&&service.reserve(new Job(service,pc,link.wire,null)))transferred=true;
            else link.wire.send("BUSY");
        }catch(Exception ignored){}
        finally{
            if(pc!=null)peers.remove(id,pc);
            trying.remove(id);
            if(!transferred)Job.close(socket);
            if(!stopped&&pc!=null&&!transferred)refresh();
        }
    }
    public void close(){
        stopped=true;
        try{cm.unregisterNetworkCallback(changes);}catch(Exception ignored){}
        DatagramSocket udp=discovery;if(udp!=null)udp.close();
        scanner.shutdownNow();clients.shutdownNow();
        for(Desktop d:peers.values())Job.close(d.registration);
        peers.clear();
    }
}
