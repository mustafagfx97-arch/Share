package com.directlink;

import java.io.*;
import java.security.MessageDigest;

/** Platform neutral application protocol. A file is acknowledged only after commit. */
final class Transfer {
    static final long LIMIT=25L*1024*1024*1024;
    interface Progress {void bytes(long count) throws IOException;}
    interface Sink extends AutoCloseable {
        OutputStream stream() throws Exception;
        void publish() throws Exception;
        void close();
    }
    interface Storage {Sink begin(String name,long size) throws Exception;}
    static void expect(Wire.Session q,String word)throws Exception{
        if(!word.equals(q.text()))throw new IOException("Missing confirmation");
    }
    static void size(long n,long expected)throws IOException {
        if(expected< -1 || expected>LIMIT || n>LIMIT || (expected>=0 && n>expected))
            throw new IOException("Invalid size");
    }
    static void send(Wire.Session q,String name,long expected,InputStream source,Progress p)throws Exception{
        size(0,expected);
        q.send("FILE");q.send(Wire.safeName(name));q.send(Long.toString(expected));
        expect(q,"ACCEPT");
        byte[] block=new byte[Wire.CHUNK];
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        long n=0;
        for(int r;(r=source.read(block))!=-1;){
            if(r==0)continue;
            n+=r;size(n,expected);
            md.update(block,0,r);q.send(block,r);p.bytes(n);
        }
        if(expected>=0 && expected!=n)throw new EOFException();
        q.send(block,0);
        byte[] hash=md.digest();
        q.send(hash,hash.length);
        expect(q,"SAVED");
        if(!MessageDigest.isEqual(hash,q.receive()))throw new IOException("Digest mismatch");
    }
    static boolean receive(Wire.Session q,Storage storage,Progress p)throws Exception{
        String command=q.text();
        if("DONE".equals(command)){q.send("DONE");return false;}
        if(!"FILE".equals(command))throw new IOException();
        String name=Wire.safeName(q.text());
        long expected=Long.parseLong(q.text());size(0,expected);
        try(Sink file=storage.begin(name,expected)){
            long n=0;
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            try(OutputStream out=new BufferedOutputStream(file.stream(),Wire.CHUNK)){
                q.send("ACCEPT");
                for(;;){
                    byte[] block=q.receive();
                    if(block.length==0)break;
                    n+=block.length;size(n,expected);
                    md.update(block);out.write(block);p.bytes(n);
                }
            }
            byte[] hash=md.digest();
            if((expected>=0&&n!=expected)||!MessageDigest.isEqual(hash,q.receive()))
                throw new IOException("Incomplete or corrupt file");
            file.publish();
            q.send("SAVED");q.send(hash,hash.length);
        }
        return true;
    }
}
