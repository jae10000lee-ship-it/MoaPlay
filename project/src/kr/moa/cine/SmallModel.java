package kr.moa.cine;
import android.content.Context;
import java.io.*;
import java.security.*;
import java.net.*;
import java.nio.file.*;
import java.util.Locale;

final class SmallModel {
    static final String WIFI="모바일 데이터에서는 받지 않습니다 · Wi-Fi에서 다시 시도하세요.";
    static final SmallModel SMALL=new SmallModel("small",190085487L,"ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb");
    static final SmallModel TINY=new SmallModel("tiny",32152673L,"818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7");
    static final SmallModel KOTOBA=new SmallModel("kotoba",537819875L,"4a3b92192b5d3578ff854a5876213e2e27af0c2d357492c2d14271e82c303658");
    final long size;
    final String name;
    final JaKoPack.Asset asset;
    SmallModel(String n,long sz,String hash){
        name=n;size=sz;boolean kotoba=n.equals("kotoba");
        String file=kotoba?"kotoba-whisper-v2.0-q5_0.bin":name+"-q5_1.bin";
        String base=kotoba?"kotoba-tech/kotoba-whisper-v2.0-ggml/resolve/e3a0cf6a62b95911703cfb97d819292e058f12c3/":"ggerganov/whisper.cpp/resolve/main/";
        asset=new JaKoPack.Asset(file,size,hash,"https://huggingface.co/"+base+"ggml-"+file);
    }
    static SmallModel at(int i){return i==3?KOTOBA:i==2?TINY:SMALL;}
    File file(Context c){return new File(c.getNoBackupFilesDir(),asset.name);}
    boolean ready(Context c){return file(c).length()==size;}
    synchronized File get(Context c,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel)throws Exception{
        if(ready(c))return file(c);
        if(PackJob.metered(c))throw new JaKoPack.Permanent("metered");
        File dir=c.getNoBackupFilesDir(),tmp=new File(dir,asset.name+".part"),legacy=new File(dir,name+".tmp");
        if(legacy.exists()&&!tmp.exists())JaKoPack.move(legacy,tmp);
        if(dir.getUsableSpace()<size-Math.min(tmp.length(),size)+16777216L)throw new IOException("space");
        status.set(name+" 연결 중");
        JaKoPack.fetch(asset,dir,0,status,cancel,size,name,()->PackJob.metered(c));
        return file(c);
    }
}
