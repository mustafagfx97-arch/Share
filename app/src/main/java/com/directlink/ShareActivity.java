package com.directlink;

import android.content.*;
import android.net.Uri;
import android.os.*;
import java.util.*;

public class ShareActivity extends MainActivity {
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        try{
            Intent i=getIntent();
            LinkedHashSet<Uri> set=new LinkedHashSet<>();
            if(Intent.ACTION_SEND.equals(i.getAction())) {
                Uri u=i.getParcelableExtra(Intent.EXTRA_STREAM);
                if(u!=null)set.add(u);
            }else if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){
                ArrayList<Uri> list=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if(list!=null)set.addAll(list);
            }else{finish();return;}
            addClip(i,set);
            for(Uri u:set)if(u==null||!"content".equals(u.getScheme())
                    ||checkUriPermission(u,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0)
                throw new SecurityException();
            select(set);
        }catch(Exception e){Ui.toast(this,"Share readable files or use the Send tab.");finish();}
    }
}
