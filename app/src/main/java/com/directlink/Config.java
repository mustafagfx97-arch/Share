package com.directlink;

import android.Manifest;
import android.content.*;
import android.os.Build;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Config {
    static final String ALIAS="directlink.pair.v1";
    static SharedPreferences p(Context c){return c.getSharedPreferences("link",0);}
    static synchronized String id(Context c){
        String id=p(c).getString("id",null);
        if(id==null){id=Wire.hex(Wire.random(16));p(c).edit().putString("id",id).commit();}
        return id;
    }
    static String name(Context c){return p(c).getString("name",Build.MODEL);}
    static boolean enabled(Context c){return p(c).getBoolean("enabled",false);}
    static boolean paired(Context c){return p(c).contains("key")||p(c).contains("wrapped");}
    static void start(Context c){c.startForegroundService(new Intent(c,LinkService.class));}
    static SecretKey localKey()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return gen.generateKey();
    }
    static synchronized void save(Context c,byte[] key)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,localKey());
        byte[] data=cipher.doFinal(key);
        if(!p(c).edit().putString("wrapped",Base64.encodeToString(data,2))
                .putString("iv",Base64.encodeToString(cipher.getIV(),2)).remove("key").remove("peers").commit())
            throw new java.io.IOException();
    }
    static synchronized byte[] load(Context c)throws Exception{
        String old=p(c).getString("key",null);
        if(old!=null){byte[] key=Wire.unhex(old);save(c,key);return key;}
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,localKey(),new GCMParameterSpec(128,Base64.decode(p(c).getString("iv",""),2)));
        return cipher.doFinal(Base64.decode(p(c).getString("wrapped",""),2));
    }
    static String[] missing(Context c){
        List<String> needed=new ArrayList<>();
        if(Build.VERSION.SDK_INT<=32)Collections.addAll(needed,Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION);
        if(Build.VERSION.SDK_INT>=31)Collections.addAll(needed,Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE,Manifest.permission.BLUETOOTH_CONNECT);
        if(Build.VERSION.SDK_INT>=33)needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        needed.removeIf(s->c.checkSelfPermission(s)==0);
        return needed.toArray(new String[0]);
    }
    static synchronized void record(Context c,String type,String line,int limit){
        String previous=p(c).getString(type,"");
        String next=new java.text.SimpleDateFormat("MM-dd HH:mm:ss",Locale.US).format(new Date())+"  "+line+"\n"+previous;
        p(c).edit().putString(type,next.substring(0,Math.min(next.length(),limit))).apply();
    }
}
