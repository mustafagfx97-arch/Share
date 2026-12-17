package com.directlink;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

public class TransactionTest {
    static final byte[] key=Wire.random(16);
    static final String a=id(),b=id(),c=id();
    static String id(){return Wire.hex(Wire.random(16));}
    static void check(boolean good){if(!good)throw new AssertionError();}
    interface Test {void run()throws Exception;}
    static void reject(Test t)throws Exception{
        try{t.run();throw new AssertionError("Unexpected acceptance");}catch(Exception expected){}
    }
    static void controls()throws Exception{
        for(String[] pair:new String[][]{{a,b},{a,c},{c,b},{b,a},{b,c},{c,a}}){
            byte[] h=Control.hello(pair[1]),n=Wire.random(16);
            Control client=new Control(key,h,n,pair[1]),server=new Control(key,h,n,null);
            byte[] ask=client.seal(new Control.Message(Control.DIRECT,pair[0],"Same name"),false);
            check(server.open(ask,false).id.equals(pair[0]));
            byte[] reply=server.seal(new Control.Message(Control.DIRECT,pair[1],"Same name"),true);
            check(client.open(reply,true).id.equals(pair[1]));
            check(Arrays.equals(client.transport(pair[0]),server.transport(pair[0])));
            check(!Arrays.equals(client.transport(pair[0]),server.transport(pair[1])));
            reject(()->new Control(key,h,n,pair[0]));
            reject(()->new Control(key,Control.hello(pair[1]),n,null).open(ask,false));
            reject(()->new Control(Wire.random(16),h,n,null).open(ask,false));
            reply[1]^=1;reject(()->client.open(reply,true));
        }
        System.out.println("PASS 3 logical identities, 6 directions, target, replay, wrong key and tamper");
    }
    static final class InMemorySink implements Transfer.Sink {
        final MessageDigest sha;
        boolean closed,saved;
        InMemorySink()throws Exception{sha=MessageDigest.getInstance("SHA-256");}
        public OutputStream stream(){return new DigestOutputStream(OutputStream.nullOutputStream(),sha);}
        public void publish(){saved=true;}
        public void close(){closed=true;}
    }
    static void stream(long length,int fault)throws Exception{
        ExecutorService worker=Executors.newSingleThreadExecutor();
        InMemorySink target=new InMemorySink();
        try(ServerSocket ss=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Future<Boolean> result=worker.submit(()->{
                try(Socket so=ss.accept()){
                    Wire.Session q=Wire.connect(so,key,true,15000);
                    check(Transfer.receive(q,(name,n)->{check(n==length);return target;},n->{}));
                    check(!Transfer.receive(q,null,null));return true;
                }catch(Exception ex){if(fault==0)throw ex;return false;}
            });
            MessageDigest src=MessageDigest.getInstance("SHA-256");
            try(Socket so=new Socket(ss.getInetAddress(),ss.getLocalPort())){
                Wire.Session q=Wire.connect(so,key,false,15000);
                if(fault!=0){
                    q.send("FILE");q.send("test.bin");q.send(Long.toString(length));
                    Transfer.expect(q,"ACCEPT");
                    q.send(new byte[100],100);
                    if(fault==2){q.send(new byte[0],0);q.send(new byte[32],32);}
                }else{
                    InputStream data=new InputStream(){
                        long left=length;
                        Random gen=new Random(52);
                        public int read(){throw new AssertionError();}
                        public int read(byte[] buf,int off,int len){
                            if(left==0)return -1;
                            gen.nextBytes(buf);int n=(int)Math.min(left,len);left-=n;return n;
                        }
                    };
                    Transfer.send(q,"test.bin",length,new DigestInputStream(data,src),n->{});
                    q.send("DONE");Transfer.expect(q,"DONE");
                }
            }
            check(result.get(20,TimeUnit.SECONDS)==(fault==0));
            check(target.closed&&target.saved==(fault==0));
            if(fault==0)check(MessageDigest.isEqual(src.digest(),target.sha.digest()));
            System.out.println("PASS "+length+" bytes · "+new String[]{"SHA-256","canceled","corrupt digest rejected"}[fault]);
        }finally{worker.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        controls();stream(1000,1);stream(100,2);
        for(long n:new long[]{0,1_000_000,100_000_000,1_000_000_000})stream(n,0);
    }
}
