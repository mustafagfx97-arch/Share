package com.directlink;
import android.content.*;import android.os.Build;import android.content.pm.*;import android.graphics.drawable.Icon;import java.util.*;import org.json.*;
final class Config {
 static SharedPreferences p(Context c){return c.getSharedPreferences("link",0);}
 static synchronized String id(Context c){String s=p(c).getString("id",null);if(s==null){s=Wire.hex(Wire.random(16));p(c).edit().putString("id",s).commit();}return s;}
 static synchronized String key(Context c){String s=p(c).getString("key",null);if(s==null){s=Wire.hex(Wire.random(16));p(c).edit().putString("key",s).commit();}return s;}
 static String name(Context c){return p(c).getString("name",Build.MODEL);}
 static boolean enabled(Context c){return p(c).getBoolean("enabled",false);}
 static class Peer {String id,name,host;long seen;boolean direct;Peer(String i,String n,String h,long t){this(i,n,h,t,false);}Peer(String i,String n,String h,long t,boolean d){id=i;name=n;host=h;seen=t;direct=d;}boolean online(){return System.currentTimeMillis()-seen<22000&&(!direct||Direct.isDirect(host));}}
 static synchronized List<Peer> peers(Context c){ArrayList<Peer> l=new ArrayList<>();try{JSONArray a=new JSONArray(p(c).getString("peers","[]"));for(int i=0;i<a.length();i++){JSONObject j=a.getJSONObject(i);l.add(new Peer(j.getString("id"),j.getString("name"),j.getString("host"),j.optLong("seen"),j.optBoolean("direct",false)));}}catch(Exception e){}return l;}
 static synchronized void update(Context c,Peer peer){List<Peer> l=peers(c);boolean fresh=true;for(Peer x:l)if(x.id.equals(peer.id)){if(Direct.auto(c)&&x.direct&&!peer.direct&&x.online())return;fresh=!x.name.equals(peer.name);break;}l.removeIf(x->x.id.equals(peer.id));l.add(0,peer);if(l.size()>12)l=l.subList(0,12);JSONArray a=new JSONArray();for(Peer x:l)try{a.put(new JSONObject().put("id",x.id).put("name",x.name).put("host",x.host).put("seen",x.seen).put("direct",x.direct));}catch(Exception e){}p(c).edit().putString("peers",a.toString()).apply();if(fresh)shortcuts(c);}
 static void shortcuts(Context c){try{ShortcutManager m=c.getSystemService(ShortcutManager.class);ArrayList<ShortcutInfo> a=new ArrayList<>();for(Peer x:peers(c)){if(a.size()>=m.getMaxShortcutCountPerActivity())break;Intent i=new Intent(c,ShareActivity.class).setAction(Intent.ACTION_VIEW).putExtra("device",x.id);a.add(new ShortcutInfo.Builder(c,x.id).setShortLabel(x.name.isEmpty()?"Phone":x.name).setLongLabel("Send to "+x.name).setIcon(Icon.createWithResource(c,R.drawable.ic_link)).setIntent(i).setCategories(Collections.singleton("com.directlink.DEVICE")).build());}m.setDynamicShortcuts(a);}catch(Exception e){}}
 static void start(Context c){c.startForegroundService(new Intent(c,LinkService.class));}
}
