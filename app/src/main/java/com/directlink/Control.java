package com.directlink;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.Cipher;

/** One challenge, one request, one reply. No file data in the control channel. */
final class Control {
    static final int PROBE=0, DIRECT=1, LAN=2, BUSY=3, ERROR=4, NO_WIFI=5, UNAVAILABLE=6, PC=7;
    static final UUID SERVICE=UUID.fromString("4e9fb663-3c1a-483a-8800-cd2e626d1001");
    static final UUID PIPE=UUID.fromString("4e9fb663-3c1a-483a-8800-cd2e626d1002");
    final byte[] root;
    final String receiver;

    static byte[] hello(String id) {
        return java.nio.ByteBuffer.allocate(32).put(Wire.unhex(id)).put(Wire.random(16)).array();
    }
    Control(byte[] key, byte[] hello, byte[] nonce, String target) throws Exception {
        if(hello.length!=32 || nonce.length!=16) throw new IOException();
        receiver=Wire.hex(Arrays.copyOf(hello,16));
        if(target!=null && !target.equals(receiver)) throw new IOException("Recipient changed");
        root=Wire.mac(key,Wire.utf("DL10/control"),hello,nonce);
    }
    byte[] key(String label) throws Exception {return Wire.mac(root,Wire.utf(label));}
    String ssid() throws Exception {return "DIRECT-DL-"+Wire.hex(key("group")).substring(0,12);}
    String pass() throws Exception {return Wire.hex(key("wifi")).substring(0,32);}
    byte[] transport(String sender) throws Exception {return Wire.mac(key("tcp"),Wire.unhex(sender));}

    static final class Message {
        final int mode, port, mhz;
        final String id, name;
        final byte[] address;
        Message(int mode,String id,String name){this(mode,id,name,new byte[4],0,0);}
        Message(int mode,String id,String name,byte[] ip,int port,int mhz) {
            this.mode=mode;this.id=id;this.name=name;this.address=ip;this.port=port;this.mhz=mhz;
        }
    }
    byte[] seal(Message msg,boolean reply) throws Exception {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(b);
        out.writeByte(msg.mode);
        out.write(Wire.unhex(msg.id));
        out.write(msg.address);
        out.writeShort(msg.port);
        out.writeShort(msg.mhz);
        String name=msg.name;
        while(Wire.utf(name).length>72) name=name.substring(0,name.length()-1);
        out.write(Wire.utf(name));
        return Wire.Session.crypt(Cipher.ENCRYPT_MODE,key(reply?"reply":"request"),0,b.toByteArray(),b.size());
    }
    Message open(byte[] sealed,boolean reply) throws Exception {
        if(sealed.length<41||sealed.length>113)throw new IOException();
        byte[] b=Wire.Session.crypt(Cipher.DECRYPT_MODE,key(reply?"reply":"request"),0,sealed,sealed.length);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(b));
        int mode=in.readUnsignedByte();
        String id=Wire.hex(Wire.read(in,16));
        byte[] ip=Wire.read(in,4);
        int port=in.readUnsignedShort(),mhz=in.readUnsignedShort();
        String name=new String(Wire.read(in,in.available()),StandardCharsets.UTF_8)
            .replaceAll("[\\p{Cc}\\p{Cf}]","").trim();
        if(name.isEmpty())name="Device";
        if(reply!=id.equals(receiver)||(!reply&&mode>LAN&&mode!=PC))throw new IOException();
        return new Message(mode,id,name,ip,port,mhz);
    }
}
