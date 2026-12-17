package com.directlink;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;

final class Downloads implements Transfer.Sink {
    static final Uri BASE=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    static final String PATH="Download/DirectLink/";
    final ContentResolver resolver;
    Uri pending;

    static void recover(Context c){
        ContentResolver r=c.getContentResolver();
        try(Cursor rows=r.query(BASE,new String[]{"_id"},"is_pending=1 AND relative_path=? AND owner_package_name=?",
                new String[]{PATH,c.getPackageName()},null)){
            while(rows!=null&&rows.moveToNext())r.delete(ContentUris.withAppendedId(BASE,rows.getLong(0)),null,null);
        }catch(Exception e){Config.record(c,"events","Pending cleanup unavailable",10000);}
    }
    Downloads(Context c,String name,long expected)throws Exception{
        resolver=c.getContentResolver();
        if(expected>=0&&new StatFs(Environment.getExternalStorageDirectory().getPath()).getAvailableBytes()<expected+1048576)
            throw new IOException();
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        String mime="apk".equals(ext)?"application/vnd.android.package-archive":MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        ContentValues v=new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME,name);
        v.put(MediaStore.Downloads.RELATIVE_PATH,PATH);
        v.put(MediaStore.Downloads.MIME_TYPE,mime==null?"application/octet-stream":mime);
        v.put(MediaStore.Downloads.IS_PENDING,1);
        pending=resolver.insert(BASE,v);
        if(pending==null)throw new IOException();
    }
    public OutputStream stream()throws Exception{
        OutputStream out=resolver.openOutputStream(pending,"w");
        if(out==null)throw new IOException();
        return out;
    }
    public void publish()throws Exception{
        ContentValues v=new ContentValues();v.put(MediaStore.Downloads.IS_PENDING,0);
        if(resolver.update(pending,v,null,null)!=1)throw new IOException();
        pending=null;
    }
    public void close(){
        if(pending!=null)try{resolver.delete(pending,null,null);}catch(Exception ignored){}
    }
    static final class Item {
        final Uri uri;
        String name="File";
        long size=-1;
        Item(Context c,Uri uri)throws Exception{
            this.uri=uri;
            if(!"content".equals(uri.getScheme()))throw new IOException();
            try(Cursor row=c.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                if(row!=null&&row.moveToFirst()){
                    int k=row.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if(k>=0&&!row.isNull(k))name=Wire.safeName(row.getString(k));
                    k=row.getColumnIndex(OpenableColumns.SIZE);
                    if(k>=0&&!row.isNull(k))size=row.getLong(k);
                }
            }
        }
    }
}
