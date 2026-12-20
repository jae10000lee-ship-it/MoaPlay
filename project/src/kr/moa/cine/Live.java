package kr.moa.cine;

import android.content.Context;
import android.os.*;
import android.net.Uri;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import static kr.moa.cine.Subs.*;

final class Live {
    // One native stream across all players. Seeking retires the old job before the next one starts.
    static final ExecutorService queue=Executors.newSingleThreadExecutor();
    interface Listener{
        void publish(Live job,ArrayList<Cue> lines,long until);
        void complete(Live job,int rc);
    }
    final Handler ui=new Handler(Looper.getMainLooper());
    volatile boolean canceled,inside;
    volatile boolean japanese;
    volatile String usage="",warning="";
    volatile int onlineCount;
    final ArrayList<Cue> drafts=new ArrayList<>();
    volatile long clock;
    final long from;
    long until;
    boolean done;volatile String phase="인식 중";volatile int directCount,backupCount,originalCount,phraseCount;boolean failed;
    Live(long start){clock=from=until=start;}
    synchronized void stop(){
        canceled=true;
        if(inside)Engine.interruptLive(true);
        notifyAll();
    }
    synchronized void update(long t){clock=t;notifyAll();}
    void updateCounts(CaptionTranslator tr){
        directCount=tr.directCount;backupCount=tr.backupCount;originalCount=tr.originals;phraseCount=tr.phraseCount;usage=tr.usage();warning=tr.warning();onlineCount=tr.onlineCount;
    }
    synchronized void pace(long pos){
        while(!canceled && pos-clock>=16000)try{wait(400);}catch(InterruptedException ex){stop();}
    }
    void start(Context context,Uri uri,String lang,String target,int model,int track,Listener listener){
        japanese="ja".equals(lang);
        queue.execute(()->{
            if(canceled)return;
            int rc=7;
            Context app=context.getApplicationContext();
            try(ParcelFileDescriptor fd=CaptionService.openSource(context,uri);
                SenseVoice sense=model==3?SenseVoice.open(app.getNoBackupFilesDir(),msg->phase=msg,()->canceled,()->PackJob.metered(app)):null;
                CaptionTranslator tr=CaptionService.translator(context,lang,target,true,msg->phase=msg,()->canceled)){
                tr.fileHash=id(uri.toString()).substring(0,8);
                String path=sense!=null?"sense-ja":(model!=0?SmallModel.at(model).get(context,msg->phase=msg,()->canceled):CaptionService.model(context)).getAbsolutePath();
                phase="인식 중";
                tr.partial=(out,edge)->{
                    if(canceled)return;
                    updateCounts(tr);
                    ui.post(()->{if(!canceled)listener.publish(Live.this,out,edge);});
                };
                Engine recognizer=new Engine(){
                    ArrayList<Cue> chunk=new ArrayList<>();
                    byte[] samples(float[] pcm){return sense.recognize(pcm);}
                    ArrayList<Cue> raw=new ArrayList<>();
                    final Speech draftSpeech=new Speech();
                    void draft(long a,long b,byte[] bytes){
                        String text=new String(bytes,StandardCharsets.UTF_8).trim();
                        draftSpeech.add(raw,lang,a,b,text);
                    }
                    void preview(long t){
                        if(t<=from||canceled)return;
                        ArrayList<Cue> copy=raw;raw=new ArrayList<>();Speech.paginate(copy);
                        ui.post(()->{
                            if(canceled)return;
                            drafts.addAll(copy);
                            until=Math.max(until,t);
                            listener.publish(Live.this,new ArrayList<>(),from);
                        });
                    }
                    String src=lang;final Speech speech=new Speech();
                    void onLanguage(String code){src=code;japanese="ja".equals(code);}
                    void onText(long a,long b,byte[] bytes){
                        String text=new String(bytes,StandardCharsets.UTF_8).trim();
                        if(text.isEmpty()||b<=a)return;
                        speech.add(chunk,src,a,b,text);
                    }
                    void onProgress(long t,long total){
                        if(canceled||t<=from)return;
                        ArrayList<Cue> out=chunk;chunk=new ArrayList<>();
                        long ready=tr.window(out,src,t,flushing||total>0&&t>=total-25);if(canceled)return;updateCounts(tr);phase="인식 중";
                        if(ready<=from&&out.isEmpty())return;
                        ui.post(()->{if(!canceled)listener.publish(Live.this,out,ready);});
                        pace(ready);
                    }
                };
                synchronized(this){if(canceled)return;Engine.interruptLive(false);inside=true;}
                rc=recognizer.transcribe(fd.getFd(),path,"live/"+lang,track,from,0,false,()->tr.sentences.pending==null?0:tr.latest);
            }catch(Throwable ex){android.util.Log.e("MoaPlay","Live captions",ex);}
            finally{synchronized(this){inside=false;}}
            final int result=(model==3?!SenseVoice.ready(SenseVoice.dir(app.getNoBackupFilesDir())):model!=0&&!SmallModel.at(model).ready(context))?10:rc;
            ui.post(()->{if(!canceled)listener.complete(this,result);});
        });
    }
}
