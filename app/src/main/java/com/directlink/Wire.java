package com.directlink;
import java.io.*; import java.net.*; import java.nio.*; import java.nio.charset.StandardCharsets; import java.security.*; import java.util.*; import javax.crypto.*; import javax.crypto.spec.*;
/** DL10: challenge-bound PSK sessions; independent AES-GCM keys per direction. */
public final class Wire {
 public static final int CHUNK=256*1024; static final SecureRandom RNG=new SecureRandom();
 public static byte[] random(int n){byte[] b=new byte[n];RNG.nextBytes(b);return b;}
 public static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
 public static byte[] unhex(String s){if(!s.matches("[0-9a-fA-F]{32}"))throw new IllegalArgumentException("Use a 32-character key");byte[] b=new byte[16];for(int i=0;i<16;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
 static byte[] mac(byte[] key,byte[]... parts)throws Exception{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));for(byte[] p:parts)m.update(p);return m.doFinal();}
 static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static byte[] read(DataInputStream in,int n)throws IOException{byte[] b=new byte[n];in.readFully(b);return b;}
 public static class Session {
  final DataInputStream in; final DataOutputStream out; final byte[] tx,rx; long sent,received;
  Session(DataInputStream i,DataOutputStream o,byte[] t,byte[] r){in=i;out=o;tx=t;rx=r;}
  static byte[] crypt(int mode,byte[] key,long seq,byte[] b,int n)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");byte[] iv=ByteBuffer.allocate(12).putInt(0).putLong(seq).array();c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));return c.doFinal(b,0,n);}
  public void send(byte[] b,int n)throws Exception{if(n<0||n>CHUNK)throw new IOException("Invalid frame");byte[] e=crypt(Cipher.ENCRYPT_MODE,tx,sent++,b,n);out.writeInt(e.length);out.write(e);out.flush();}
  public void send(String s)throws Exception{byte[] b=utf(s);send(b,b.length);}
  public byte[] receive()throws Exception{int n=in.readInt();if(n<16||n>CHUNK+16)throw new IOException("Invalid frame");byte[] b=read(in,n);return crypt(Cipher.DECRYPT_MODE,rx,received++,b,n);}
  public String text()throws Exception{return new String(receive(),StandardCharsets.UTF_8);}
 }
 public static Session connect(Socket s,byte[] key,boolean server)throws Exception{return connect(s,key,server,30000);}
 public static Session connect(Socket s,byte[] key,boolean server,int timeout)throws Exception{
  s.setSoTimeout(timeout);s.setTcpNoDelay(true);DataInputStream in=new DataInputStream(new BufferedInputStream(s.getInputStream(),CHUNK));DataOutputStream out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream(),CHUNK));byte[] a,b;
  if(server){a=random(32);out.writeInt(0x444c1001);out.write(a);out.flush();b=read(in,32);}else{if(in.readInt()!=0x444c1001)throw new IOException("Wrong protocol");a=read(in,32);b=random(32);out.write(b);out.flush();}
  byte[] c=mac(key,utf("DL10/client"),a,b),d=mac(key,utf("DL10/server"),a,b);Session q=new Session(in,out,server?d:c,server?c:d);
  if(server){if(!q.text().equals("hello"))throw new IOException("Authentication failed");q.send("ready");}else{q.send("hello");if(!q.text().equals("ready"))throw new IOException("Authentication failed");}return q;
 }
 public static String safeName(String n){n=n.replaceAll("[\\\\/\\p{Cntrl}]","_").trim();if(n.isEmpty()||n.equals(".")||n.equals(".."))n="file";return n.length()>180?n.substring(0,180):n;}
}
