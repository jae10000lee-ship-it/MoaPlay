package kr.moa.cine;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.database.Cursor;
import android.provider.*;
import android.content.res.AssetFileDescriptor;
import java.io.*;
import java.util.*;
import static kr.moa.cine.Subs.id;
final class Cloud {
    static boolean remote(Uri u){
        return !"file".equals(u.getScheme())&&!Arrays.asList("kr.moa.cine.sample","com.android.externalstorage.documents","com.android.providers.media.documents","com.android.providers.downloads.documents","media").contains(u.getAuthority());
    }
    static File dir(Context c){return new File(c.getCacheDir(),"cloud");}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("cloud198",0);}
    static File file(Context c,Uri u){
        String name=prefs(c).getString(id(u.toString()),"");
        return name.isEmpty()?null:new File(dir(c),name);
    }
    static ParcelFileDescriptor open(Context c,Uri u)throws IOException{
        File f=file(c,u);
        if(f==null)return c.getContentResolver().openFileDescriptor(u,"r");
        if(!f.isFile())throw new FileNotFoundException("cloud_missing");
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    static boolean reusable(Context c,Uri u,File f)throws IOException{
        if(f==null||!f.isFile())return false;
        try(FileInputStream in=new FileInputStream(f)){return MediaId.of(in.getChannel()).equals(SegmentCache.key(c,u));}
    }
    interface Ask{void allow(long size)throws IOException;}
    static ParcelFileDescriptor prepare(Context c,Uri u,String title,Ask ask,Transfer.Progress cb)throws Exception{
        if(CaptionService.SAMPLE.equals(u)||CaptionService.JAPAN.equals(u))return CaptionService.openSource(c,u);
        ContentResolver r=c.getContentResolver();
        long size=-1,modified=0;boolean virtual=false;
        try(Cursor q=r.query(u,null,null,null,null)){
            if(q!=null&&q.moveToFirst()){
                int i=q.getColumnIndex(OpenableColumns.SIZE);
                if(i>=0&&!q.isNull(i))size=q.getLong(i);
                i=q.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS);
                virtual=i>=0&&(q.getInt(i)&DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT)!=0;
                i=q.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if(i>=0)modified=q.getLong(i);
            }
        }catch(IllegalArgumentException ignored){}
        ParcelFileDescriptor pipe=null;
        if(!remote(u)&&!virtual){
            pipe=r.openFileDescriptor(u,"r");
            if(pipe==null)throw new FileNotFoundException();
            try{android.system.Os.lseek(pipe.getFileDescriptor(),0,android.system.OsConstants.SEEK_SET);return pipe;}
            catch(android.system.ErrnoException nonseekable){}
        }
        String key=id(u.toString()),meta=id(size+"|"+title);
        File old=file(c,u);
        if(meta.equals(prefs(c).getString(key+"meta",""))&&modified==prefs(c).getLong(key+"date",0)&&reusable(c,u,old)){
            if(pipe!=null)pipe.close();old.setLastModified(System.currentTimeMillis());return open(c,u);
        }
        File dir=dir(c);dir.mkdirs();
        try{
            if(size>0&&dir.getUsableSpace()<size*1.1)throw new IOException("space");
            if(PackJob.metered(c))ask.allow(size);
            String ext=title.replaceFirst("^.*[.]","").toLowerCase(Locale.ROOT);
            if(!ext.matches("[a-z0-9]{1,7}"))ext="video";
            File dest=new File(dir,meta+"-"+key+"-"+modified+"."+ext);
            InputStream src;
            if(virtual){
                String[] types=r.getStreamTypes(u,"video/*");
                if(types==null||types.length==0)throw new IOException();
                AssetFileDescriptor afd=r.openTypedAssetFileDescriptor(u,types[0],null);
                if(afd==null)throw new IOException();
                src=afd.createInputStream();size=-1;
            }else src=pipe==null?r.openInputStream(u):new ParcelFileDescriptor.AutoCloseInputStream(pipe);
            if(src==null)throw new IOException();
            try(InputStream in=src){Transfer.copy(in,dest,size,cb);}
            prefs(c).edit().putString(key,dest.getName()).putString(key+"meta",meta).putLong(key+"date",modified).apply();
            return open(c,u);
        }finally{if(pipe!=null)pipe.close();}
    }
    static long clean(Context c,Uri playing,boolean delete,boolean expired){
        File[] files=dir(c).listFiles();long bytes=0;
        CaptionService.Work w=CaptionService.current;
        if(files!=null)for(File f:files){
            if(playing!=null&&f.equals(file(c,playing))||w!=null&&!w.done&&f.equals(file(c,w.uri)))continue;
            if(f.getName().endsWith(".part")&&System.currentTimeMillis()-f.lastModified()<86400000L)continue;
            if(delete&&(!expired||System.currentTimeMillis()-f.lastModified()>604800000L)&&f.delete())continue;
            bytes+=f.length();
        }
        return bytes;
    }
}
