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
    volatile int onlineCount,lateLines,errorLines,gemLines,assistLines,cacheLines,replaced,requests,retries;volatile long deepChars;
    String lang="ja";
    volatile String lastSwitch="",error199="";
    final ArrayList<Cue> drafts=new ArrayList<>();
    volatile long clock;
    volatile float speed=1;volatile boolean waiting;   // set by the player loop
    long heard;                                       // recognizer edge, drafts only
    final long from;
    long until;
    boolean done;volatile String phase="인식 중";volatile int directCount,backupCount,originalCount,phraseCount;boolean failed;
    Live(long start){clock=from=until=heard=start;}
    synchronized void stop(){
        canceled=true;
        if(inside)Engine.interruptLive(true);
        notifyAll();
    }
    synchronized void update(long t){clock=t;notifyAll();}
    void updateCounts(CaptionTranslator tr){
        lateLines=tr.lateLines;errorLines=tr.errorLines;gemLines=tr.gemLines;assistLines=tr.assistLines;cacheLines=tr.cacheLines;replaced=tr.replaced;
        if(tr.online instanceof OnlineTranslator){
            OnlineTranslator a=(OnlineTranslator)tr.online,b=a.peer;
            if(a.chain!=null){int n=0;long k=0;for(OnlineTranslator t:a.chain){n+=t.provider>=2?t.sent:0;k+=t.provider==1?t.sentChars:0;}requests=n;deepChars=k;}
            else requests=(a.provider>=2?a.sent:0)+(b!=null&&b.provider==3?b.sent:0);retries=a.retries;
            if(a.chain==null)deepChars=(a.provider==1?a.sentChars:0)+(b!=null&&b.provider==1?b.sentChars:0);
        }
        shares=tr.shares();
        if(!tr.lastSwitch.isEmpty())lastSwitch=tr.lastSwitch;
        error199=tr.issue();
        deepCount=tr.deepCount;directCount=tr.directCount;backupCount=tr.backupCount;originalCount=tr.originals;phraseCount=tr.phraseCount;usage=tr.usage();warning=fallbackWarning+tr.warning();onlineCount=cloudCount+tr.onlineCount;
    }
    volatile boolean paused;
    long lead=Lookahead.LIMIT_MS;
    BatteryManager power;
    synchronized void pace(long pos){
        while(!retired&&!canceled && pos-clock>=lead&&!paused&&(power==null||!power.isCharging()))try{wait(400);}catch(InterruptedException ex){stop();}
    }
    volatile boolean audioMode;
    int cloudCount;volatile int deepCount;volatile String shares="";
    String fallbackWarning="";
    long resume,length;
    int track;boolean pair;
    volatile boolean retired;
    SegmentCache cache;
    synchronized void retire(){retired=true;if(inside)Engine.interruptLive(true);notifyAll();}
    long covered;
    static String settingsOf(Context app){
        android.content.SharedPreferences p=app.getSharedPreferences("moa",Context.MODE_PRIVATE);
        Map<String,String> terms=Collections.emptyMap();
        try{terms=JaKoPhrases.parse(p.getString("lex18",""));}catch(IllegalArgumentException ignored){}
        return SegmentCache.config(p.getInt("talk18",0),terms);
    }
    void cover(long end){if(cache!=null&&!canceled){cache.cover(covered,end,length);covered=end;}}

    static boolean audioEnabled(android.content.SharedPreferences p,String lang,String target){
        return "ja".equals(lang)&&"ko".equals(target)&&OnlineKey.enabled(p,true)
            &&(OnlineKey.primary(p,true)==3||OnlineKey.dual(p,true))&&p.getBoolean("voice198",false);
    }
    synchronized boolean enter(){
        if(canceled||retired)return false;
        Engine.interruptLive(false);inside=true;return true;
    }
    // Serialized on Live.queue. Decode only the failed PCM block, never reopen or seek the movie.
    final class LocalFallback extends Engine implements AutoCloseable {
        final Context app;
        final int selected;
        final OnlineTranslator audioClient;
        final Speech speech=new Speech();
        CaptionTranslator translator;
        SenseVoice sense;
        String path,name;
        ArrayList<Cue> rows;
        LocalFallback(Context app,int selected,OnlineTranslator audioClient){this.app=app;this.selected=selected;this.audioClient=audioClient;}
        void onProgress(long t,long duration){}
        void onText(long a,long b,byte[] text){speech.add(rows,"ja",a,b,new String(text,StandardCharsets.UTF_8).trim());}
        void prepare()throws Exception{
            if(translator==null){
                translator=CaptionService.translator(app,"ja","ko",true,msg->phase=msg,()->canceled,true);
                translator.memory=cache;
                if(translator.online instanceof OnlineTranslator)((OnlineTranslator)translator.online).meter=audioClient.meter;
            }
            if(path!=null||sense!=null)return;
            if((selected==1||selected==2)&&SmallModel.at(selected).ready(app)){
                name=selected==1?"Small":"Tiny";path=SmallModel.at(selected).file(app).getAbsolutePath();
            }else if(selected!=0&&SenseVoice.ready(SenseVoice.dir(app.getNoBackupFilesDir()))){
                try{sense=new SenseVoice(SenseVoice.dir(app.getNoBackupFilesDir()));name="SenseVoice";return;}
                catch(Exception|LinkageError ignored){}
            }
            if(sense==null&&path==null){name="Base";path=CaptionService.model(app).getAbsolutePath();}
        }
        ArrayList<Cue> segment(float[] pcm,long a,long b){
            rows=new ArrayList<>();
            try{
                prepare();
                if(sense!=null)onText(a,b,sense.recognize(pcm));
                else if(recognizePcm(pcm,path,a)!=0)throw new IllegalStateException();
                int before=translator.onlineCount;
                translator.apply(rows,"ja");
                if(translator.onlineCount>before)fallbackWarning+=" + DeepL";
                updateCounts(translator);
                usage=name;
            }catch(Exception|LinkageError e){warning="기기 인식 실패 · 다음 구간 계속";rows.clear();}
            return rows;
        }
        public void close(){
            try{if(sense!=null)sense.close();}catch(Exception ignored){}
            finally{if(translator!=null)translator.close();}
        }
    }
    int audio(Context app,Uri uri,int track,int selected,Listener listener)throws Exception{
        android.content.SharedPreferences settings=app.getSharedPreferences("moa",Context.MODE_PRIVATE);
        Map<String,String> terms=Collections.emptyMap();
        try{terms=JaKoPhrases.parse(settings.getString("lex18",""));}catch(IllegalArgumentException ignored){}
        try(OnlineTranslator client=OnlineKey.open(settings,()->canceled||!audioEnabled(settings,"ja","ko"),terms,true,3)){
            if(client==null||client.provider!=3){fallbackWarning="Gemini 키 확인 필요";return -1;}
            client.bind(SegmentCache.key(app,uri),resume);
            audioMode=true;
            phase="Gemini 음성 직접 번역";
            try(ParcelFileDescriptor fd=CaptionService.openSource(app,uri);LocalFallback fallback=new LocalFallback(app,selected,client)){
                if(cache==null)return -1;
                AudioScene stream=new AudioScene(client,resume,cache,(rows,edge)->{
                    if(canceled)return;
                    client.advance(edge);
                    if("ok".equals(client.reason())){
                        if(!rows.isEmpty())onlineCount=++cloudCount+(fallback.translator==null?0:fallback.translator.onlineCount);
                        phase="Gemini 음성 직접 번역";usage=client.modelUsed;
                        fallbackWarning="";warning=client.notice();error199="";
                    }
                    ui.post(()->{if(!canceled)listener.publish(this,rows,edge);});
                    synchronized(this){
                        while(!retired&&!canceled&&!client.cancel.stopped()&&edge-clock>=60000)
                            try{wait(250);}catch(InterruptedException e){stop();}
                    }
                });
                stream.local=(pcm,a,b)->{
                    phase="기기 처리 중";
                    fallbackWarning=(OnlineTranslator.settingsError(client.reason())?"Gemini 설정 확인 필요":
                        client.disabled?"Gemini 음성 이용 불가":"Gemini 음성 일시 오류")+" → 기기 인식";
                    warning=fallbackWarning;
                    ArrayList<Cue> local=fallback.segment(pcm,a,b);
                    error199=fallbackWarning;lastSwitch=client.problem();return local;
                };
                if(!enter())return 1;
                return stream.run(fd.getFd(),track,resume);
            }
        }
    }
    void start(Context context,Uri uri,String lang,String target,int selected,int track,Listener listener){
        resume=from;
        audioMode=audioEnabled(context.getSharedPreferences("moa",Context.MODE_PRIVATE),lang,target);
        japanese="ja".equals(lang);
        queue.execute(()->{
            if(canceled)return;
            int rc=7;
            Context app=context.getApplicationContext();
            lead=1000L*app.getSharedPreferences("moa",0).getInt("ahead198",90);
            power=app.getSystemService(BatteryManager.class);
            if(pair){
                try{
                    cache=SegmentCache.get(app,uri,track,lang);
                    cache.cfg=settingsOf(app);
                    app.getSharedPreferences("moa",0).edit().putInt(SegmentCache.key(app,uri)+".track",track).putString(SegmentCache.key(app,uri)+".lang",lang).apply();
                    ArrayList<Cue> cached=cache.range(0,Long.MAX_VALUE);
                    List<long[]> gaps=cache.coverage(from,length>from?length:Long.MAX_VALUE);
                    resume=gaps.isEmpty()?length:gaps.get(0)[0];
                    ui.post(()->listener.publish(this,cached,resume));
                    if(gaps.isEmpty()){ui.post(()->listener.complete(this,0));return;}
                }catch(RuntimeException ignored){cache=null;}
            }
            covered=resume;
            boolean audioBackup=audioMode;
            if(audioMode){
                try{rc=audio(app,uri,track,selected,listener);}
                catch(Exception|LinkageError e){rc=7;warning="Gemini 음성 처리 오류";}
                if(rc!=-1||canceled){
                    synchronized(this){inside=false;}
                    final int result=rc;
                    ui.post(()->{if(!canceled)listener.complete(this,result);});return;
                }
                audioMode=false;
            }
            int model=audioBackup?(selected==3?SenseVoice.ready(SenseVoice.dir(app.getNoBackupFilesDir()))?3:0:selected>0&&SmallModel.at(selected).ready(app)?selected:0):selected;
            if(audioBackup){
                fallbackWarning+=" → "+(model==3?"SenseVoice":model==1?"Small":model==2?"Tiny":"Base")+" 기기 인식"+(OnlineKey.dual(app.getSharedPreferences("moa",Context.MODE_PRIVATE),true)?" + DeepL":"");
                warning=fallbackWarning;phase="기기 번역 전환 중";usage="";
            }
            try(ParcelFileDescriptor fd=CaptionService.openSource(context,uri);
                SenseVoice sense=model==3?SenseVoice.open(app.getNoBackupFilesDir(),msg->phase=msg,()->canceled):null;
                CaptionTranslator tr=CaptionService.translator(context,lang,target,true,msg->phase=msg,()->canceled,audioBackup)){
                tr.video(SegmentCache.key(app,uri),resume);tr.memory=cache;
                String path=sense!=null?"sense-ja":(model!=0?SmallModel.at(model).get(context,msg->phase=msg,()->canceled):CaptionService.model(context)).getAbsolutePath();
                phase="인식 중";
                tr.partial=(out,edge)->{
                    if(canceled)return;
                    updateCounts(tr);
                    ui.post(()->{if(!canceled)listener.publish(Live.this,out,edge);});
                };
                Scenes scenes=Scenes.open(cache,tr,resume);
                if(scenes!=null){
                    scenes.retired=()->retired;
                    scenes.clock=new DeadlineRouter.Clock(){
                        public long at(){return clock;}
                        public double speed(){return speed;}
                        public boolean waiting(){return Live.this.waiting;}
                        public boolean paused(){return paused&&!Live.this.waiting;}
                    };
                }
                Engine recognizer=new Engine(){
                    boolean async(){return true;}
                    String names(){return scenes==null?"":scenes.story.prompt();}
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
                        pace(t);if(retired)return;ArrayList<Cue> copy=raw;raw=new ArrayList<>();Speech.paginate(copy);
                        ui.post(()->{
                            if(canceled)return;
                            drafts.addAll(copy);
                            // Recognized is not translated. Only finished Korean may move "until".
                            heard=Math.max(heard,t);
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
                        if(canceled||retired||t<=resume)return;
                        ArrayList<Cue> out=chunk;chunk=new ArrayList<>();
                        boolean end=flushing||total>0&&t>=total-25;
                        if(cache!=null)out.removeIf(c->cache.coverage(c.a,c.b).isEmpty());
                        long ready=scenes==null?tr.window(out,src,t,end):scenes.feed(out,src,t,total,end,pitch);if(canceled)return;cover(ready);updateCounts(tr);phase="인식 중";
                        if(ready<=from&&out.isEmpty())return;
                        ui.post(()->{if(!canceled)listener.publish(Live.this,out,ready);});

                    }
                };
                if(!enter())return;
                rc=recognizer.transcribe(fd.getFd(),path,"live/"+lang,track,resume,0,false,()->scenes!=null&&!scenes.builder.pending.isEmpty()?scenes.builder.pending.get(scenes.builder.pending.size()-1).b:tr.sentences.pending==null?0:tr.latest);
            }catch(Throwable ex){android.util.Log.e("MoaPlay","Live captions",ex);}
            finally{synchronized(this){inside=false;}}
            final int result=(model==3?!SenseVoice.ready(SenseVoice.dir(app.getNoBackupFilesDir())):model!=0&&!SmallModel.at(model).ready(context))?10:rc;
            ui.post(()->{if(!canceled)listener.complete(this,result);});
        });
    }
}
