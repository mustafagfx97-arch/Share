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
