package kr.moa.cine;
import com.google.android.gms.tasks.*;
import com.google.mlkit.nl.translate.*;
import com.google.mlkit.common.model.DownloadConditions;
import java.util.concurrent.*;
import java.util.*;
import static kr.moa.cine.Subs.*;

import kr.moa.cine.CaptionTranslator.*;
final class MlKitTranslator implements TextTranslator {
    final String target;
    final Status status;
    final Cancel cancel;
    volatile String lastReason="not_ready";
    public String reason(){return lastReason;}
    String source;
    Translator translator;
    Task<?> pending;
    private final Set<String> unavailable=new HashSet<>();
    final boolean live;
    private int timeouts;
    long setupMs;
    MlKitTranslator(String target,Status status,Cancel cancel,boolean live){
        this.live=live;
        this.target=target;this.status=status;this.cancel=cancel;
    }
    <T>T await(Task<T> task,int seconds)throws Exception{
        for(int i=0;i<seconds*4;i++){
            if(cancel.stopped())throw new InterruptedException();
            try{return Tasks.await(task,250,TimeUnit.MILLISECONDS);}catch(TimeoutException e){}
        }
        throw new TimeoutException();
    }
    private boolean prepare(String detected){
        if(detected==null||unavailable.contains(detected))return false;
        long start=System.nanoTime();
        try{
            String lang=TranslateLanguage.fromLanguageTag(detected);
            if(lang==null)return false;
            if(lang.equals(source)&&translator!=null){
                if(pending==null)return true;
                if(!pending.isComplete()){lastReason="not_ready";return false;}
                await(pending,1);pending=null;return true;
            }
            close();
            status.set(lang.equals("ja")&&target.equals("ko")?"ML Kit 준비 · 약 89MB":"번역 언어팩 준비 중");
            translator=Translation.getClient(new TranslatorOptions.Builder().setSourceLanguage(lang).setTargetLanguage(target).build());
            pending=translator.downloadModelIfNeeded(new DownloadConditions.Builder().build());
            source=lang;
            try{await(pending,live?1:120);}
            catch(TimeoutException e){lastReason="timeout";return false;}
            pending=null;
            return true;
        }catch(Exception|LinkageError e){
            unavailable.add(detected);close();return false;
        }finally{setupMs+=(System.nanoTime()-start)/1000000;}
    }
    public long setupMillis(){return setupMs;}
    public String translate(String lang,String text)throws Exception{
        lastReason="unavailable";
        if(cancel.stopped()){lastReason="canceled";return null;}
        if(!prepare(lang)){if(cancel.stopped())lastReason="canceled";return null;}
        status.set("ML Kit 번역 중");
        try{
            String result=await(translator.translate(text),live||timeouts>=2?2:12);
            timeouts=0;lastReason=result==null||result.trim().isEmpty()?"empty":"ok";return result;
        }catch(TimeoutException e){timeouts++;lastReason="timeout";return null;}catch(InterruptedException e){lastReason="canceled";return null;}catch(Exception e){lastReason="unavailable";return null;}
    }
    public void close(){
        try{if(translator!=null)translator.close();}catch(Exception|LinkageError ignored){}
        translator=null;source=null;pending=null;
    }
}
