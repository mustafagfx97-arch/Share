package com.directlink;

import android.content.*;
import android.net.*;
import android.net.wifi.*;
import android.net.wifi.p2p.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Per-transfer Wi-Fi lease. No process-wide binding or default-route fallback. */
@SuppressWarnings("deprecation")
final class WifiPath implements AutoCloseable {
    final LinkService service;
    final ConnectivityManager cm;
    final WifiP2pManager p2p;
    final Handler main=new Handler(Looper.getMainLooper());
    final Control control;
    WifiP2pManager.Channel channel;
    ConnectivityManager.NetworkCallback request;
    final CompletableFuture<Route> ready=new CompletableFuture<>();
    volatile boolean closed,owner,registered,initiated;
    String ssid,offlinePassword;
    WifiPath(LinkService s,Control c){
        service=s;control=c;cm=s.getSystemService(ConnectivityManager.class);
        p2p=s.getSystemService(WifiP2pManager.class);
    }
    static final class Route {
        final InetAddress ip;
        final int prefix,mhz;
        final String iface;
        final Network network;
        Route(InetAddress ip,int prefix,int mhz,String iface,Network network){
            this.ip=ip;this.prefix=prefix;this.mhz=mhz;this.iface=iface;this.network=network;
        }
        boolean accepts(InetAddress other){
            return other instanceof Inet4Address && !other.equals(ip) && !other.isLoopbackAddress()
                && !other.isMulticastAddress() && prefix>=1 && prefix<=32 && sameSubnet(ip,other,prefix);
        }
        static boolean sameSubnet(InetAddress a,InetAddress b,int prefix){
            byte[] x=a.getAddress(),y=b.getAddress();
            for(int i=0;i<prefix;i++)if(((x[i/8]^y[i/8])&(128>>(i%8)))!=0)return false;
            return true;
        }
        void verify(Socket socket)throws Exception{
            NetworkInterface nic=NetworkInterface.getByName(iface);
            if(nic==null||!nic.isUp()||!Collections.list(nic.getInetAddresses()).contains(ip)
                    ||!ip.equals(socket.getLocalAddress())||!accepts(socket.getInetAddress()))
                throw new IOException("Wrong Wi-Fi interface");
        }
    }
    Route fromNetwork(Network n,LinkProperties links){
        NetworkCapabilities caps=cm.getNetworkCapabilities(n);
        if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                ||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||links==null||links.getInterfaceName()==null)return null;
        int mhz=caps.getTransportInfo() instanceof WifiInfo?((WifiInfo)caps.getTransportInfo()).getFrequency():0;
        for(LinkAddress a:links.getLinkAddresses())if(a.getAddress() instanceof Inet4Address)
            return new Route(a.getAddress(),a.getPrefixLength(),mhz,links.getInterfaceName(),n);
        return null;
    }
    Route lan(InetAddress destination)throws IOException{
        for(Network n:cm.getAllNetworks()){
            Route r=fromNetwork(n,cm.getLinkProperties(n));
            if(r!=null&&(destination==null||r.accepts(destination)))return r;
        }
        throw new IOException("No shared Wi-Fi");
    }
    final BroadcastReceiver changes=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){inspect();}
    };
    void inspect(){
        if(closed||!initiated||ready.isDone())return;
        try{
            p2p.requestGroupInfo(channel,g->{
                if(closed||g==null||!ssid.equals(g.getNetworkName())||owner!=g.isGroupOwner())return;
                try{
                    NetworkInterface nic=NetworkInterface.getByName(g.getInterface());
                    if(nic==null||!nic.isUp())return;
                    for(InterfaceAddress a:nic.getInterfaceAddresses())if(a.getAddress() instanceof Inet4Address){
                        ready.complete(new Route(a.getAddress(),a.getNetworkPrefixLength(),g.getFrequency(),nic.getName(),null));
                        return;
                    }
                }catch(Exception e){service.log("Direct interface pending");}
            });
        }catch(Exception e){ready.completeExceptionally(e);}
    }
    // Group events may arrive before DHCP configures the interface. Recheck only while acquiring.
    final Runnable reconcile=new Runnable(){
        public void run(){
            if(closed||ready.isDone())return;
            inspect();main.postDelayed(this,900);
        }
    };
    void begin(boolean five,int frequency){
        if(closed)return;
        try{
            WifiP2pConfig.Builder builder=new WifiP2pConfig.Builder().setNetworkName(ssid)
                .setPassphrase(offlinePassword!=null?offlinePassword:control.pass()).enablePersistentMode(false);
            if(owner)builder.setGroupOperatingBand(five?WifiP2pConfig.GROUP_OWNER_BAND_5GHZ:WifiP2pConfig.GROUP_OWNER_BAND_AUTO);
            else if(frequency>0)builder.setGroupOperatingFrequency(frequency);
            WifiP2pManager.ActionListener listener=new WifiP2pManager.ActionListener(){
                public void onSuccess(){
                    if(closed){removeMatching();return;}
                    initiated=true;service.log(owner?"group creation accepted":"join accepted");reconcile.run();
                }
                public void onFailure(int reason){
                    service.log((owner?"group rejected ":"join rejected ")+reason);
                    if(closed)return;
                    if(owner&&five){begin(false,0);return;}
                    if(!owner&&frequency>0){begin(false,0);return;}
                    ready.completeExceptionally(new IOException());
                }
            };
            if(owner)p2p.createGroup(channel,builder.build(),listener);
            else p2p.connect(channel,builder.build(),listener);
        }catch(Exception e){ready.completeExceptionally(e);}
    }
    Route direct(boolean hosting,int frequency)throws Exception{
        owner=hosting;if(offlinePassword==null)ssid=control.ssid();
        if(closed)throw new IOException();
        channel=p2p.initialize(service,Looper.getMainLooper(),()->ready.completeExceptionally(new IOException()));
        if(channel==null)throw new IOException();
        IntentFilter f=new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if(Build.VERSION.SDK_INT>=33)service.registerReceiver(changes,f,Context.RECEIVER_EXPORTED);
        else service.registerReceiver(changes,f);
        registered=true;
        boolean five=service.getSystemService(WifiManager.class).is5GHzBandSupported()
            && !Config.p(service).getBoolean("autoBand",false);
        p2p.requestGroupInfo(channel,g->{
            if(closed)return;
            if(g!=null){service.log("P2P occupied");ready.completeExceptionally(new IOException());return;}
            begin(hosting&&five,frequency);
        });
        return ready.get(hosting?17:25,TimeUnit.SECONDS);
    }
    Route systemJoin(InetAddress dest)throws Exception{
        WifiNetworkSpecifier spec=new WifiNetworkSpecifier.Builder().setSsid(control.ssid())
            .setWpa2Passphrase(control.pass()).build();
        NetworkRequest req=new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(spec).build();
        request=new ConnectivityManager.NetworkCallback(){
            public void onLinkPropertiesChanged(Network n,LinkProperties l){
                Route r=fromNetwork(n,l);
                if(r!=null&&r.accepts(dest))ready.complete(r);
            }
            public void onUnavailable(){ready.completeExceptionally(new IOException());}
            public void onLost(Network n){ready.completeExceptionally(new IOException());}
        };
        cm.requestNetwork(req,request,45000);
        return ready.get(47,TimeUnit.SECONDS);
    }
    void removeMatching(){
        try{
            p2p.requestGroupInfo(channel,g->{
                try{
                    if(g!=null&&ssid.equals(g.getNetworkName())){
                        p2p.removeGroup(channel,new WifiP2pManager.ActionListener(){
                            public void onSuccess(){channel.close();}
                            public void onFailure(int r){service.log("group cleanup rejected "+r);channel.close();}
                        });
                    }else{
                        if(!owner&&initiated&&g==null)p2p.cancelConnect(channel,null);
                        channel.close();
                    }
                }catch(Exception e){channel.close();}
            });
        }catch(Exception e){channel.close();}
    }
    public void close(){
        if(closed)return;
        closed=true;ready.cancel(false);main.removeCallbacksAndMessages(null);
        if(registered)try{service.unregisterReceiver(changes);}catch(Exception ignored){}
        if(request!=null)try{cm.unregisterNetworkCallback(request);}catch(Exception ignored){}
        if(channel!=null)removeMatching();
    }
}
