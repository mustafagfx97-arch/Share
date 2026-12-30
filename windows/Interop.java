package com.directlink;
import java.net.*;
import java.io.*;
import java.util.*;
import java.security.*;
class Interop {
    static String pc="11111111111111111111111111111111";
    static byte[] key;
    static InetAddress local;
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static DeskWire.Channel listen(Socket socket,String who)throws Exception{
        return new DeskWire.Channel(socket,key,pc,who,"Same label","LISTEN");
    }
    static void offline()throws Exception{
        String me="d".repeat(32);
        byte[] data=new byte[10000000];new Random(55).nextBytes(data);
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(data);
        try(ServerSocket listener=new ServerSocket(DeskWire.OFFLINE,1,local)){
            listener.setSoTimeout(15000);
            check(new File("phone.ready").createNewFile());
            try(Socket socket=listener.accept()){
                check(pc.equals(DeskWire.identify(socket,key)));
                DeskWire.Channel c=new DeskWire.Channel(socket,key,pc,me,"Offline phone","DUPLEX");
                check(!c.offlineOffer(me,()->true));
                Transfer.send(c.wire,"offline.bin",data.length,new ByteArrayInputStream(data),n->{});
                c.wire.send("DONE");Transfer.expect(c.wire,"DONE");
            }
            try(Socket socket=listener.accept()){
                check(pc.equals(DeskWire.identify(socket,key)));
                DeskWire.Channel c=new DeskWire.Channel(socket,key,pc,me,"Offline phone","DUPLEX");
                check(c.offlineOffer(me,()->false));c.wire.send("READY");
                ByteArrayOutputStream sink=new ByteArrayOutputStream();
                while(Transfer.receive(c.wire,(name,size)->new Transfer.Sink(){
                    public OutputStream stream(){return sink;}
                    public void publish(){}
                    public void close(){}
                },n->{})){}
                check(Arrays.equals(hash,MessageDigest.getInstance("SHA-256").digest(sink.toByteArray())));
            }
        }
        System.out.println("PASS offline PC outbound TCP twice, 10 MB both directions, SHA-256 matches");
    }
    public static void main(String[] argv)throws Exception{
        key=Wire.unhex(PairPassword.derive("Test-Password-2026"));
        local=InetAddress.getByName("127.0.0.1");
        byte[] nonce=Wire.random(16),query=DeskWire.query(key,nonce);
        try(DatagramSocket s=new DatagramSocket()){
            s.setSoTimeout(5000);s.send(new DatagramPacket(query,query.length,local,DeskWire.PORT));
            byte[] b=new byte[70];s.receive(new DatagramPacket(b,b.length));
            check(pc.equals(DeskWire.verify(key,nonce,b)));
            b[23]^=1;
            try{DeskWire.verify(key,nonce,b);throw new AssertionError();}catch(IOException expected){}
        }
        System.out.println("PASS Windows UDP discovery and tamper rejection");
        try(Socket bad=new Socket(local,DeskWire.PORT)){
            try{new DeskWire.Channel(bad,Wire.random(16),pc,"a".repeat(32),"Other","LISTEN");throw new AssertionError();}
            catch(IOException expected){}
        }
        System.out.println("PASS wrong pairing key rejected");
        try(Socket a=new Socket(local,DeskWire.PORT);Socket b=new Socket(local,DeskWire.PORT);Socket c=new Socket(local,DeskWire.PORT)){
            listen(a,"a".repeat(32));DeskWire.Channel chosen=listen(b,"b".repeat(32));listen(c,"c".repeat(32));
            Map<String,byte[]> hashes=new HashMap<>();
            try(Socket push=new Socket(local,DeskWire.PORT)){
                Wire.Session q=new DeskWire.Channel(push,key,pc,"a".repeat(32),"Same label","PUSH").wire;
                Transfer.expect(q,"READY");
                for(int n:new int[]{1,100}){
                    byte[] bytes=new byte[n*1000000];new Random(n).nextBytes(bytes);
                    String name="sample-"+n+".bin";
                    hashes.put(name,MessageDigest.getInstance("SHA-256").digest(bytes));
                    Transfer.send(q,name,bytes.length,new ByteArrayInputStream(bytes),count->{});
                }
                q.send("DONE");Transfer.expect(q,"DONE");
            }
            System.out.println("PASS Java to Windows, 1 MB and 100 MB with save receipts");
            chosen.awaitOffer("b".repeat(32));chosen.wire.send("READY");
            while(Transfer.receive(chosen.wire,(name,size)->new Transfer.Sink(){
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                public OutputStream stream(){return new DigestOutputStream(OutputStream.nullOutputStream(),hash);}
                public void publish(){check(Arrays.equals(hash.digest(),hashes.remove(name)));}
                public void close(){}
            },count->{})){}
            check(hashes.isEmpty());check(a.getInputStream().available()==0&&c.getInputStream().available()==0);
            System.out.println("PASS Windows to selected Java phone only, 3 IDs, two matching SHA-256 digests");
        }
        offline();
    }
}
