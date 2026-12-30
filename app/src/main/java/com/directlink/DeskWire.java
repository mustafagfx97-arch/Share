package com.directlink;

import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;

/** Shared by Android and the real Windows interoperability tests. */
final class DeskWire {
    static final int PORT=45976;
    static final byte[] QUERY=Wire.utf("DLPC1?"), REPLY=Wire.utf("DLPC1!");
    static byte[] query(byte[] key,byte[] nonce)throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(QUERY);out.write(nonce);out.write(Wire.mac(key,QUERY,nonce));
        return out.toByteArray();
    }
    static String verify(byte[] key,byte[] nonce,byte[] reply)throws Exception {
        if(reply.length!=70||!Arrays.equals(REPLY,Arrays.copyOf(reply,6))
                ||!Arrays.equals(nonce,Arrays.copyOfRange(reply,6,22))
                ||!MessageDigest.isEqual(Wire.mac(key,Arrays.copyOf(reply,38)),Arrays.copyOfRange(reply,38,70)))
            throw new IOException("Unauthenticated discovery");
        return Wire.hex(Arrays.copyOfRange(reply,22,38));
    }
    static final int OFFLINE=45977;
    // The PC opens the TCP socket. It proves group membership before seeing phone metadata.
    static String identify(Socket socket,byte[] key)throws Exception{
        socket.setSoTimeout(6500);
        byte[] nonce=Wire.random(16);
        OutputStream out=socket.getOutputStream();
        out.write(Wire.utf("DLGO1!"));out.write(nonce);out.flush();
        String id=verify(key,nonce,Wire.read(new DataInputStream(socket.getInputStream()),70));
        out.write(1);out.flush();
        return id;
    }
    static final class Channel {
        final String name;
        final Wire.Session wire;
        Channel(Socket socket,byte[] key,String target,String id,String name,String mode)throws Exception {
            socket.setKeepAlive(true);
            wire=Wire.connect(socket,Wire.mac(key,Wire.utf("DLPC1/session"),Wire.unhex(target)),false,7000);
            wire.send(mode);wire.send(target);wire.send(id);wire.send(name);
            Transfer.expect(wire,"HERE");Transfer.expect(wire,target);
            this.name=wire.text().replaceAll("[\\p{Cc}\\p{Cf}]","").trim();
            if(this.name.length()>120||this.name.isEmpty())throw new IOException("Invalid PC name");
            socket.setSoTimeout(90000);
        }
        boolean offlineOffer(String id,java.util.function.BooleanSupplier pending)throws Exception {
            for(;;){
                String action=wire.text();
                if("PING".equals(action)){
                    if(pending.getAsBoolean()){
                        wire.send("PUSH");
                        Transfer.expect(wire,"READY");return false;
                    }
                    wire.send("PONG");
                }else if("OFFER".equals(action)){
                    Transfer.expect(wire,id);return true;
                }else throw new IOException("Unknown PC request");
            }
        }
        void awaitOffer(String id)throws Exception {
            while(true){
                String action=wire.text();
                if("PING".equals(action)){wire.send("PONG");continue;}
                if(!"OFFER".equals(action))throw new IOException("Invalid message");
                Transfer.expect(wire,id);return;
            }
        }
    }
}
