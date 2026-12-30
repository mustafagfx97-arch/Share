package com.directlink;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
/** An offline peer must prove the pairing key with the current challenge. */
final class OfflineTest {
    public static void main(String[] args)throws Exception{
        byte[] key=Wire.random(16),pc=Wire.random(16);
        byte[] replay=null;
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            for(int i=0;i<3;i++){
                try(Socket dial=new Socket(server.getInetAddress(),server.getLocalPort());Socket phone=server.accept()){
                    FutureTask<String> identity=new FutureTask<>(()->DeskWire.identify(phone,key));
                    new Thread(identity).start();
                    dial.setSoTimeout(4000);
                    DataInputStream in=new DataInputStream(dial.getInputStream());
                    if(!Arrays.equals(Wire.read(in,6),Wire.utf("DLGO1!")))throw new AssertionError();
                    byte[] nonce=Wire.read(in,16);
                    ByteArrayOutputStream b=new ByteArrayOutputStream();
                    b.write(DeskWire.REPLY);b.write(nonce);b.write(pc);
                    b.write(Wire.mac(i==2?Wire.random(16):key,b.toByteArray()));
                    if(i==0)replay=b.toByteArray();
                    dial.getOutputStream().write(i==1?replay:b.toByteArray());
                    try{
                        if(!identity.get(5,TimeUnit.SECONDS).equals(Wire.hex(pc))||i!=0||in.read()!=1)throw new AssertionError();
                    }catch(ExecutionException invalid){
                        if(i==0||!(invalid.getCause() instanceof IOException))throw invalid;
                    }
                }
            }
        }
        System.out.println("PASS offline PC proof, replay and wrong-password rejection");
    }
}
