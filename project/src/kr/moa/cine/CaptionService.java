package kr.moa.cine;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import static kr.moa.cine.Subs.*;
public final class CaptionService extends Service {
    static volatile Work current;
    static final Uri JAPAN=Uri.parse("content://kr.moa.cine.sample/ja");
    static final Uri SAMPLE=Uri.parse("content://kr.moa.cine.sample/intro");
    static ParcelFileDescriptor openSource(Context c,Uri u)throws IOException{
        boolean jp=JAPAN.equals(u);
        String name=jp?"japanese.mp4":"sample.mp4";
        if(!jp&&!SAMPLE.equals(u))return Cloud.open(c,u);
        return bundled(c,name,jp);
    }
    private static synchronized ParcelFileDescriptor bundled(Context c,String name,boolean jp)throws IOException{
        File f=new File(c.getNoBackupFilesDir(),name);
        if(f.length()!=(jp?494891L:815573L))try(InputStream src=c.getAssets().open(name)){
            Files.copy(src,f.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    static CaptionTranslator translator(Context context,String lang,String target,boolean live,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel){
        return translator(context,lang,target,live,status,cancel,false);
    }
    static CaptionTranslator translator(Context context,String lang,String target,boolean live,CaptionTranslator.Status status,CaptionTranslator.Cancel cancel,boolean audioBackup){
        SharedPreferences settings=context.getSharedPreferences("moa",MODE_PRIVATE);
        boolean llmPrimary=!live&&"ko".equals(target)&&("ja".equals(lang)||"auto".equals(lang))
            &&"llm".equals(settings.getString("engine18","onnx"))&&LlamaPack.ready(LlamaPack.directory(context.getNoBackupFilesDir()));
        // All local engines report through the same fallback-aware status line.
        class LocalStatus implements CaptionTranslator.Status {
            CaptionTranslator owner;
            public void set(String msg){status.set(owner==null?msg:owner.progress(msg));}
        }
        LocalStatus localStatus=new LocalStatus();
        JaKoOnnxTranslator direct=null;
        if("ko".equals(target)&&("auto".equals(lang)||"ja".equals(lang))&&context.getSharedPreferences("moa",MODE_PRIVATE).getBoolean("direct15",true)){
            File dir=JaKoPack.directory(context.getNoBackupFilesDir());
            direct=new JaKoOnnxTranslator(dir,localStatus,cancel,live,true);
            Context app=context.getApplicationContext();
            direct.download=()->PackJob.schedule(app,false,false);
            try{if(!llmPrimary&&("ja".equals(lang)||JaKoPack.ready(dir)))direct.warm();}
            catch(RuntimeException|LinkageError error){direct.close();direct=null;}
        }
        CaptionTranslator tr=new CaptionTranslator(target,status,cancel,direct,new MlKitTranslator(target,localStatus,cancel,live));
        localStatus.owner=tr;
        TranslationLog.init(context.getFilesDir());
        tr.record=()->settings.getBoolean("diag19",false);
        tr.assist=settings.getBoolean("phrases18",true);
        try{tr.personal=JaKoPhrases.parse(settings.getString("lex18",""));}catch(IllegalArgumentException ignored){}
        tr.live=live;
        tr.local=!live||!OnlineKey.custom(settings)||OnlineKey.chosen(settings).contains(ChainRouter.DEVICE);
        if(OnlineKey.enabled(settings,live)&&Lang.scene(lang,target)){
            OnlineTranslator client=audioBackup?OnlineKey.audioBackup(settings,cancel,tr.personal):OnlineKey.route(settings,live,cancel,tr.personal);
            if(client!=null){
                client.batchMode=!live;
                // A draft that misses its line is worthless, so live DeepL calls are never repeated.
                if(live&&client.provider==3&&client.peer!=null)client.peer.once=true;
                for(OnlineTranslator t:client.helpers)t.batchMode=!live;
            }
            tr.foreign=()->settings.getBoolean("ok200.lang",false);
            tr.online=client;
            tr.onlineName=audioBackup?"DeepL":OnlineTranslator.NAMES[OnlineKey.primary(settings,live)];
            if(tr.online==null&&(!audioBackup||OnlineKey.dual(settings,true)))tr.onlineFailure="키 오류 · 다시 입력";
        }
        if(!live&&"ko".equals(target)&&("ja".equals(lang)||"auto".equals(lang))&&"llm".equals(settings.getString("engine18","onnx"))){
            File dir=LlamaPack.directory(context.getNoBackupFilesDir());
            LlamaTranslator local=new LlamaTranslator(dir,settings.getInt("talk18",0),tr.personal,cancel,localStatus);
            local.pss=()->{
                Debug.MemoryInfo info=new Debug.MemoryInfo();
                Debug.getMemoryInfo(info);return info.getTotalPss();
            };
            tr.llm=local;
        }
        return tr;
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(CaptionStatus.trim(level))LlamaTranslator.trim();
    }
    static class Work {
        final Uri uri; final long from,end; final String lang; final int track; final boolean careful,resume;
        final int modelIndex;
        final String title;
        final long created=SystemClock.elapsedRealtime();
        volatile boolean timedOut;
        volatile int originals;
        final Estimate estimate=new Estimate();
        final String target;
        
        volatile long started,eta;
        String remaining(){
            if(done||stop)return "";
            if(now>=total&&total>from)return "마무리 중";
            if(eta==0)return "시간 계산 중";
            long sec=Math.max(1,(eta-SystemClock.elapsedRealtime()+999)/1000);
            return "약 "+(sec>=3600?sec/3600+"시간 "+sec/60%60+"분":sec>=60?((sec+59)/60)+"분":sec+"초")+" 남음";
        }
        final ArrayList<Cue> lines=new ArrayList<>();
        volatile long total,now; volatile int count;
        volatile boolean stop,done,saved;
        volatile String message="모델 준비 중";
        Work(Intent i){
            uri=i.getData();lang=i.getStringExtra("lang");japanese="ja".equals(lang);track=i.getIntExtra("track",0);
            from=now=i.getLongExtra("from",0);end=i.getLongExtra("end",0);
            target=i.getStringExtra("target");modelIndex=i.getIntExtra("model",0);
            title=i.getStringExtra("title");originals=i.getIntExtra("originals",0);resume=i.getBooleanExtra("resume",false);
            careful=i.getBooleanExtra("careful",false);total=i.getLongExtra("duration",0);
            if(end>0)total=total>0?Math.min(end,total):end;
        }
        boolean preview(){return end>0;}
        volatile boolean japanese;
        String display(){return message+(japanese&&"ko".equals(target)?PackJob.suffix():"");}
        int percent(){return total<=from?0:(int)Math.max(0,Math.min(done?100:99,(now-from)*100/(total-from)));}
        synchronized ArrayList<Cue> copy(){return new ArrayList<>(lines);}
        synchronized void add(List<Cue> c){SubtitleTimeline.merge(lines,c);count=lines.size();}
        void cancel(){stop=true;try{Engine.interrupt(true);}catch(Throwable ignored){}}
    }
    static File file(Context c,Uri u){return new File(c.getFilesDir(),SegmentCache.key(c,u)+".srt");}
    static File partial(Context c,Uri u){return new File(c.getFilesDir(),SegmentCache.key(c,u)+".part");}
    static SharedPreferences checkpoints(Context c,Uri u){
        return c.getSharedPreferences("checkpoint-"+SegmentCache.key(c,u),MODE_PRIVATE);
    }
    static Intent resumeJob(Context c,Uri u,String title){
        SharedPreferences p=checkpoints(c,u);
        long pos=p.getLong("pos",0);
        if(p.getLong("end",0)>0||pos<=0||!partial(c,u).isFile())return null;
        return new Intent(c,CaptionService.class).setData(u).putExtra("title",title).putExtra("resume",true)
            .putExtra("from",pos).putExtra("end",p.getLong("end",0)).putExtra("duration",p.getLong("duration",0))
            .putExtra("lang",p.getString("lang","auto")).putExtra("target",p.getString("target","auto"))
            .putExtra("track",p.getInt("track",0)).putExtra("model",p.getInt("model",0))
            .putExtra("originals",p.getInt("originals",0)).putExtra("careful",p.getBoolean("careful",false));
    }
    private void checkpoint(Work w,File draft)throws IOException{
        if(w.preview()||w.now<=w.from)return;
        save(draft,w.copy());
        checkpoints(this,w.uri).edit().putLong("pos",w.now).putLong("end",w.end).putLong("duration",w.total)
            .putString("lang",w.lang).putString("target",w.target).putInt("model",w.modelIndex).putInt("track",w.track)
            .putInt("originals",w.originals).putBoolean("careful",w.careful).commit();
    }
    private void result(Work w){
        try{
            String title=w.preview()?"1분 미리보기":w.saved?"자막 생성 완료":w.timedOut?"시스템 시간 제한":"자막 생성 중단";
            String desc=w.message+" · 소요 "+clock(SystemClock.elapsedRealtime()-w.created);
            PendingIntent open=PendingIntent.getActivity(this,2,new Intent(this,Main.class).setAction(Intent.ACTION_VIEW).setData(w.uri),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            nm.notify(ID+1,new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title+" · "+w.title).setContentText(desc).setStyle(new Notification.BigTextStyle().bigText(desc))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build());
        }catch(Exception ignored){}
    }
    private NotificationManager nm;
    private PowerManager.WakeLock lock;
    private long lastNotif;
    private static final int ID=37;
    private static final String CHANNEL="subtitles";
    private Notification notice(Work w){
        Intent intent=new Intent(this,Main.class).setAction("kr.moa.cine.RESUME");
        PendingIntent open=PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,CaptionService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle("모아플레이  ·  AI 자막 생성 중")
           .setContentText(w.display()+" · "+w.remaining()).setProgress(100,w.percent(),w.total<=w.from)
           .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"중지",stop).build()).build();
    }
    public IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent i,int flags,int startId){
        if(i==null || "stop".equals(i.getAction())){
            if(current!=null&&!current.done)current.cancel();else stopSelf();
            return START_NOT_STICKY;
        }
        if(current!=null&&!current.done)return START_NOT_STICKY;
        final Work w=new Work(i);current=w;
        try{
            nm=getSystemService(NotificationManager.class);
            nm.cancel(ID+1);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"자막 생성 진행 상황",NotificationManager.IMPORTANCE_LOW));
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,notice(w),Build.VERSION.SDK_INT>=35?ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING:ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID,notice(w));
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MoaPlay:Captions");
            lock.acquire(6L*3600*1000);
            new Thread(()->process(w),"CaptionWorker").start();
        }catch(Exception e){w.message="백그라운드 처리를 시작할 수 없습니다. 앱을 다시 열어 주세요.";w.done=true;stopSelf();}
        return START_NOT_STICKY;
    }
    static synchronized File model(Context context)throws IOException{
        File f=new File(context.getNoBackupFilesDir(),"base-q5_1.bin");
        if(f.length()==59707625L)return f;
        File tmp=new File(context.getNoBackupFilesDir(),"new-model");
        try(InputStream in=context.getAssets().open("ggml-base-q5_1.bin")){
            Files.copy(in,tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }
        if(tmp.length()!=59707625L)throw new IOException();
        Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.REPLACE_EXISTING);
        return f;
    }
    private void status(Work w,String msg){
        w.message=msg;
        long now=SystemClock.elapsedRealtime();
        if(now-lastNotif>1500){lastNotif=now;try{nm.notify(ID,notice(w));}catch(Exception ignored){}}
    }
    private void process(Work w){
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT);
        File draft=partial(this,w.uri),dest=file(this,w.uri);
        try(ParcelFileDescriptor fd=openSource(this,w.uri);
            SenseVoice sense=w.modelIndex==4&&"ja".equals(w.lang)?SenseVoice.open(getNoBackupFilesDir(),msg->status(w,msg),()->w.stop):null;
            CaptionTranslator tr=translator(this,w.lang,w.target,false,msg->status(w,msg),()->w.stop)){
            tr.video(SegmentCache.key(this,w.uri),w.from);
            SegmentCache cache=Lang.scene(w.lang,w.target)?SegmentCache.get(this,w.uri,w.track,w.lang):null;
            if(cache!=null)cache.cfg=Live.settingsOf(this);
            tr.memory=cache;
            if(w.resume){
                ArrayList<Cue> prior=Subs.load(draft);
                prior.removeIf(c->c.b>w.from);
                w.add(prior);
            }
            String path=sense!=null?"sense-ja":(w.modelIndex!=0?SmallModel.at(w.modelIndex).get(this,msg->status(w,msg),()->w.stop):model(this)).getAbsolutePath();
            status(w,"음성 인식 준비 중");
            w.started=SystemClock.elapsedRealtime();
            Engine.interrupt(false);
            if(w.stop){w.message="자막 생성을 중지했습니다.";return;}
            final int priorOriginals=w.originals;
            // Publish translated phrases promptly, but checkpoint only complete windows.
            if(Lang.scene(w.lang,w.target))
                tr.partial=(out,edge)->{if(!w.stop){w.add(out);w.now=edge;w.originals=priorOriginals+tr.originals;}};
            Scenes scenes=Scenes.open(cache,tr,w.from);
            Engine engine=new Engine(){
                String names(){return scenes==null?"":scenes.story.prompt();}
                boolean async(){return scenes!=null;}
                long covered=w.from,decoded=w.from;
                byte[] samples(float[] pcm){return sense.recognize(pcm);}
                long setup;
                final Speech speech=new Speech();
                final int previous=w.originals;
                String src=w.lang;
                ArrayList<Cue> chunk=new ArrayList<>();
                void onLanguage(String code){src=code;w.japanese="ja".equals(code);}
                void onText(long a,long b,byte[] bytes){
                    String text=new String(bytes,StandardCharsets.UTF_8).trim();
                    if(!text.isEmpty()&&b>a){
                        speech.add(chunk,src,a,b,text);
                    }
                }
                void onProgress(long t,long total){
                    if(w.stop)return;
                    if(t<=w.from){w.estimate.begin(SystemClock.elapsedRealtime(),t);return;}
                    boolean end=flushing||total>0&&t>=total-25||w.end>0&&t>=w.end-25,restored=false;
                    if(cache!=null&&t>decoded){
                        if(cache.coverage(decoded,t).isEmpty()){
                            chunk.clear();restored=true;
                            if(scenes!=null)chunk.addAll(cache.sources(decoded,t,false));
                            else w.add(cache.range(decoded,t));
                        }else if(scenes!=null){
                            chunk.removeIf(c->cache.coverage(c.a,c.b).isEmpty());
                            for(Cue c:cache.sources(decoded,t,false))if(cache.coverage(c.a,c.b).isEmpty()){chunk.add(c);restored=true;}
                            chunk.sort(java.util.Comparator.comparingLong(c->c.a));
                        }
                        decoded=t;
                    }
                    t=scenes==null?tr.window(chunk,src,t,end):scenes.feed(chunk,restored&&"auto".equals(w.lang)?"auto":src,t,total,end,pitch);
                    if(w.stop)return;
                    if(cache!=null){cache.cover(covered,t,total);covered=t;}
                    w.originals=previous+tr.originals;
                    w.add(chunk);chunk.clear();
                    w.now=t;if(total>w.from)w.total=total;
                    long tick=SystemClock.elapsedRealtime();
                    w.eta=w.estimate.progress(tick,t,w.total,tr.setupMs-setup);
                    setup=tr.setupMs;
                    w.message=(tr.usage().isEmpty()?"":tr.usage()+" · ")+(w.originals>0?"원문 유지 "+w.originals+"개 · ":"음성 인식 중  ")+(w.total>w.from?w.percent()+"%":clock(t))+tr.warning();
                    long now=SystemClock.elapsedRealtime();
                    try{checkpoint(w,draft);}catch(IOException e){w.message="임시 저장 실패 · 남은 공간 확인";}
                    if(t>w.from || now-lastNotif>2200){lastNotif=now;try{nm.notify(ID,notice(w));}catch(Exception ignored){}}
                }
            };
            int rc=0;
            if(cache!=null&&w.total>w.from&&cache.coverage(w.from,w.total).isEmpty()){
                if(scenes==null||cache.sources(w.from,w.total,true).isEmpty())w.add(cache.range(w.from,w.total));
                else{
                    ArrayList<Cue> src=cache.sources(w.from,w.total,false);
                    scenes.feed(src,w.lang,w.total,w.total,true,0);w.add(src);
                }
                w.now=w.total;
            }else rc=engine.transcribe(fd.getFd(),path,w.lang,w.track,w.from,w.end,w.careful,()->scenes!=null&&!scenes.builder.pending.isEmpty()?scenes.builder.pending.get(scenes.builder.pending.size()-1).b:tr.sentences.pending==null?0:tr.latest);
            android.content.SharedPreferences pref=getSharedPreferences("moa",0);
            if(rc==0&&!w.stop&&scenes!=null&&scenes.gem.provider==3&&"ja".equals(w.lang)&&"best".equals(pref.getString("batchMode198",""))
                    &&pref.getBoolean("ok198.best."+OnlineKey.dual(pref,false),false)&&!scenes.gem.cancel.stopped()){
                ArrayList<Cue> review=cache.sources(w.from,w.end>0?w.end:Long.MAX_VALUE,true);
                review.removeIf(c->c.b-c.a>20000||Japanese.translationInput(c.text).isEmpty());
                if(!review.isEmpty()&&!scenes.gem.blocked())try(ParcelFileDescriptor again=openSource(this,w.uri)){
                    w.message="기기 초안 음성 재확인 중";
                    AudioScene pass=new AudioScene(scenes.gem,w.from,cache,(rows,edge)->{
                        for(Cue row:rows)synchronized(w){
                            w.lines.removeIf(old->old.a>=row.a&&old.a<row.b);
                            ArrayList<Cue> one=new ArrayList<>();one.add(row);Speech.paginate(one);w.add(one);tr.onlineCount++;
                        }
                    });
                    pass.review=review;
                    pass.run(again.getFd(),w.track,w.from);
                }catch(Exception ignored){w.message="기기 초안 유지";}
            }
            if(w.stop)rc=1;
            if(rc==0 && w.count>0){
                if(!w.preview()){
                save(dest,w.copy());Subs.remove(draft);checkpoints(this,w.uri).edit().clear().apply();
                getSharedPreferences("moa",MODE_PRIVATE).edit().remove(SegmentCache.key(this,w.uri)+"-delay").apply();
                w.saved=true;}
                w.message=(w.preview()?"미리보기 · 저장 안 함 ":"자막 ")+w.count+"개 완료"+(w.resume?" · 엔진 횟수는 재개 이후":"")+tr.warning()+(tr.onlineCount>0?" · 온라인 "+tr.onlineCount:"")+(tr.llmCount>0?" · LLM "+tr.llmCount:"")+(tr.directCount>0?" · ONNX "+tr.directCount:"")+(tr.phraseCount>0?" · 사전 "+tr.phraseCount:"")+(tr.backupCount>0?" · ML Kit "+tr.backupCount:"")+(w.originals>0?" · 번역 불가 "+w.originals+"개 원문 유지":"");
            }else if(rc==1){
                if(w.preview())w.message="미리보기 중지 · 기존 자막 유지";else if(w.count>0){checkpoint(w,draft);w.message="중지 · "+w.count+"개 임시 저장";}
                else w.message="자막 생성을 중지했습니다.";
            }else{
                String[] errors={"인식한 말소리가 없습니다. 음성 언어를 직접 지정해 보세요.","중지했습니다.","영상 파일을 읽지 못했습니다. 기기에 저장한 파일로 시도해 주세요.","선택한 오디오 트랙을 찾을 수 없습니다.","이 오디오 형식은 자막 생성에 지원되지 않습니다.","AI 모델을 열지 못했습니다.","음성 인식에 실패했습니다. 다른 구간을 선택해 주세요.","메모리가 부족합니다. 다른 앱을 닫고 다시 시도해 주세요.","이 구간에서 소리를 찾을 수 없습니다."};
                w.message=errors[Math.max(0,Math.min(8,rc))];
            }
        }catch(Throwable e){
            android.util.Log.e("MoaPlay","Caption processing failed",e);
            w.message=w.stop?"생성을 중지했습니다.":"cloud_missing".equals(e.getMessage())?"임시 영상이 사라졌어요. 드라이브에서 다시 받기 후 시도하세요.":"space".equals(e.getMessage())?"모델 저장 공간이 부족합니다.":(w.modelIndex==4?!SenseVoice.ready(SenseVoice.dir(getNoBackupFilesDir())):w.modelIndex!=0&&!SmallModel.at(w.modelIndex).ready(this))?"모델 다운로드 실패 · 다시 시도하거나 기본 모델을 선택하세요.":"자막 생성 실패. 기기 저장 공간과 파일 접근 권한을 확인해 주세요.";
        }finally{
            new Handler(Looper.getMainLooper()).post(()->{
                if(lock!=null&&lock.isHeld())lock.release();
                stopForeground(STOP_FOREGROUND_REMOVE);w.done=true;if(!w.timedOut)result(w);stopSelf();
            });
        }
    }
    @Override public void onTimeout(int id,int type){Work w=current;if(w!=null&&!w.done){w.timedOut=true;w.cancel();w.message="시스템이 작업을 중지했습니다. 마지막 저장 위치 "+clock(w.now);result(w);}stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public void onDestroy(){if(lock!=null&&lock.isHeld())lock.release();super.onDestroy();}
}
