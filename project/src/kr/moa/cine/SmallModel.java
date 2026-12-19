package kr.moa.cine;
import android.content.Context;
import java.io.*;
import java.security.*;
import java.net.*;
import java.nio.file.*;
import java.util.Locale;

final class SmallModel {
    static final SmallModel SMALL=new SmallModel("small",190085487L,"ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb");
    static final SmallModel TINY=new SmallModel("tiny",32152673L,"818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7");
    final long size;
    final String name,digest;
    SmallModel(String n,long sz,String hash){name=n;size=sz;digest=hash;}
    static SmallModel at(int i){return i==2?TINY:SMALL;}
    File file(Context c){return new File(c.getNoBackupFilesDir(),name+"-q5_1.bin");}
    boolean ready(Context c){return file(c).length()==size;}
    synchronized File get(Context c,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel)throws Exception{
        if(ready(c))return file(c);
        File tmp=new File(c.getNoBackupFilesDir(),name+".tmp");
        URL url=new URL("https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-"+name+"-q5_1.bin");
        for(int k=0;k<3;k++){
            if(cancel.stopped())throw new InterruptedException();
            if(tmp.length()>size)tmp.delete();
            if(c.getNoBackupFilesDir().getUsableSpace()<size-tmp.length()+16777216L)throw new IOException("space");
            status.set(name+" 연결 중 "+(k+1)+"/3");
            try{
                if(tmp.length()<size)fetch(url,tmp,status,cancel);
                MessageDigest md=MessageDigest.getInstance("SHA-256");
                byte[] buf=new byte[65536];
                try(InputStream in=new FileInputStream(tmp)){
                    int n;while((n=in.read(buf))!=-1)md.update(buf,0,n);
                }
                StringBuilder hash=new StringBuilder();
                for(byte b:md.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
                if(!hash.toString().equals(digest)){tmp.delete();throw new IOException("hash");}
                Files.move(tmp.toPath(),file(c).toPath(),StandardCopyOption.REPLACE_EXISTING);
                return file(c);
            }catch(IOException e){if(k==2)throw e;Thread.sleep(800L*(k+1));}
        }
        throw new IOException();
    }
    void fetch(URL url,File tmp,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel)throws Exception{
        long total=tmp.length(),last=-1;
        HttpURLConnection conn=(HttpURLConnection)url.openConnection();
        try{
            conn.setConnectTimeout(16000);conn.setReadTimeout(18000);
            conn.setRequestProperty("Accept-Encoding","identity");
            if(total>0)conn.setRequestProperty("Range","bytes="+total+"-");
            int code=conn.getResponseCode();
            if(code==200)total=0;
            else if(code!=206||!String.valueOf(conn.getHeaderField("Content-Range")).startsWith("bytes "+total+"-")){
                if(code==416||code==206)tmp.delete();
                throw new IOException("HTTP "+code);
            }
            try(InputStream in=conn.getInputStream();FileOutputStream out=new FileOutputStream(tmp,total>0)){
                byte[] buf=new byte[65536];int n;
                while((n=in.read(buf))!=-1){
                    if(cancel.stopped())throw new InterruptedException();
                    total+=n;if(total>size)throw new IOException();
                    out.write(buf,0,n);
                    if(total*100/size!=last){last=total*100/size;status.set(name+" "+last+"%");}
                }
            }
            if(total!=size)throw new EOFException();
        }finally{conn.disconnect();}
    }
}
