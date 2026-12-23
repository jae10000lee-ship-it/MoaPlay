package kr.moa.cine;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import android.text.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.videolan.libvlc.*;
import org.videolan.libvlc.util.VLCVideoLayout;
import static android.view.Gravity.*;
import static android.view.ViewGroup.LayoutParams.*;
import static kr.moa.cine.Subs.*;
import static kr.moa.cine.CaptionService.Work;

public final class Main extends Ui implements Live.Listener {
    static final int OPEN=5,SUBTITLE=6,EXPORT=7,JP_LIVE=30,JP_CREATE=31;
    static final String[] LANG={"자동 감지","한국어","영어","일본어","중국어","스페인어","프랑스어","독일어","베트남어","태국어","인도네시아어","러시아어","이탈리아어","포르투갈어"};
    static final String[] CODES={"auto","ko","en","ja","zh","es","fr","de","vi","th","id","ru","it","pt"};
    static final float[] SPEEDS={.5f,.75f,1f,1.25f,1.5f,1.75f,2f,2.5f};
    final Handler h=new Handler(Looper.getMainLooper());
    final ExecutorService io=Executors.newFixedThreadPool(2);
    SharedPreferences prefs;AudioManager audio; AudioFocusRequest focus;
    FrameLayout root,stage,controls;LinearLayout app,lower;
    VideoData data;
    static class VideoData{Uri uri;String title,key;VideoData(Uri u,String name){uri=u;title=name;key=id(u.toString());}}
    LibVLC vlc;Playback player;VLCVideoLayout vlcView;ParcelFileDescriptor descriptor;
    TextView now,remaining,subtitle,banner,subHeading,aiBtn,rateBtn,homeJob,seekInfo,empty;
    Glyph play,cc,expand,lock;SeekBar timeline;ProgressBar progress;
    ListView list;Rows adapter;
    ArrayList<Cue> cues=new ArrayList<>(); int highlight=-1;
    int speed=2,scale=0,sizeIndex=1,lang=0;long delay=0,position=0,duration=0,pendingJump=-1,stamp=0,skipUpdate=0;
    boolean full,locked,dragging,atEnd,showSubs=true,resumed,repeat,loaded,ready,mutedControls,hasFocus,opening;
    int leftInset,topInset,rightInset,bottomInset;
    Work observed;int seenCount=-1;boolean doneSeen,awaiting;
    String exportName;
    Intent permissionJob;
    boolean packMobile;
    TextView previewBadge,liveDetail,homePack,sourceToggle;
    boolean dual;
    final java.util.concurrent.atomic.AtomicBoolean fetching=new java.util.concurrent.atomic.AtomicBoolean();
    volatile boolean stopSmall;
    volatile String fetchProgress="";
    Runnable removeBack;
    void playerBack(boolean enabled){
        if(removeBack!=null){removeBack.run();removeBack=null;}
        if(enabled&&Build.VERSION.SDK_INT>=33)removeBack=Back33.register(this);
    }
    static class Back33 {
        static Runnable register(Main a){
            android.window.OnBackInvokedDispatcher d=a.getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback cb=a::onBackPressed;
            d.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,cb);
            return ()->d.unregisterOnBackInvokedCallback(cb);
        }
    }
    volatile int requestSerial;
    boolean waitSync;
    int liveModel,reported;
    File exportFile(){return new File(getCacheDir(),exportName);}
    final Runnable hide=()->{if(player!=null&&player.isPlaying())setChrome(false);};
    final Runnable refresh=new Runnable(){public void run(){
        if(isFinishing()||isDestroyed()||!resumed)return;
        if(openCreate&&loaded)offerJapanCreate();
        watchWork();
        if(player!=null&&data!=null){
            if(!dragging && !atEnd && ready && SystemClock.uptimeMillis()>=skipUpdate){
                long pos=player.getTime(),len=player.getLength();
                if(pos>=0)position=pos;
                if(live!=null){
                    live.paused=!waiting&&!player.isPlaying();live.speed=player.isPlaying()||waiting?Math.max(.5f,SPEEDS[speed]):1;
                    live.waiting=waiting;live.update(position);liveUI();
                    pace("다음 자막 준비 중");settingsChanged();
                }
                if(len>0)duration=len;
                positionUI();
                if(SystemClock.uptimeMillis()-stamp>4500){remember();stamp=SystemClock.uptimeMillis();}
            }
            updateSubtitle();
        }
        h.postDelayed(this,data==null?700:180);
    }};
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("moa",MODE_PRIVATE);
        OnlineKey.migrate(prefs);OnlineKey.upgrade(prefs);io.execute(()->Cloud.clean(this,null,true,true));
        sizeIndex=prefs.getInt("size",1);lang=prefs.getInt("lang",3);dual=prefs.getBoolean("dual18",true);
        audio=getSystemService(AudioManager.class);setVolumeControlStream(AudioManager.STREAM_MUSIC);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener(change->{if(change<0){waiting=false;if(live!=null)liveUI();hasFocus=false;if(player!=null&&player.isPlaying())player.pause();}}).build();
        root=new FrameLayout(this);root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){
                Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                leftInset=s.left;topInset=s.top;rightInset=s.right;bottomInset=s.bottom;
            }else {leftInset=in.getSystemWindowInsetLeft();rightInset=in.getSystemWindowInsetRight();topInset=in.getSystemWindowInsetTop();bottomInset=in.getSystemWindowInsetBottom();}
            applyInsets();return in;
        });
        setContentView(root);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(1792);
        if(b!=null&&b.getString("uri")!=null)open(Uri.parse(b.getString("uri")),b.getString("title"));
        else if(!handle(getIntent()))home();
    }
    void applyInsets(){if(root!=null)root.setPadding(full?0:leftInset,full?0:topInset,full?0:rightInset,full?0:bottomInset);}
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handle(i);}
    boolean handle(Intent intent){
        if("kr.moa.cine.PACK".equals(intent.getAction())){
            if(data==null)home();
            h.post(()->{
                if(isFinishing()||isDestroyed())return;
                Sheet sh=new Sheet("일한 모델 관리");
                modelControls(sh,new int[]{3},new int[]{1},new int[]{0},true);
                sh.show();
            });
            return true;
        }
        Uri u=null;
        if("kr.moa.cine.RESUME".equals(intent.getAction()) && CaptionService.current!=null)u=CaptionService.current.uri;
        else if(Intent.ACTION_VIEW.equals(intent.getAction()))u=intent.getData();
        else if(Intent.ACTION_SEND.equals(intent.getAction()))u=intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if(u==null || !"content".equals(u.getScheme()))return false;
        if(data==null||!u.equals(data.uri))select(u);
        return true;
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        if(data!=null){b.putString("uri",data.uri.toString());b.putString("title",data.title);}
        b.putBoolean("packMobile",packMobile);b.putString("export",exportName);b.putParcelable("pendingJob",permissionJob);
    }
    @Override protected void onRestoreInstanceState(Bundle b){super.onRestoreInstanceState(b);packMobile=b.getBoolean("packMobile");exportName=b.getString("export");permissionJob=b.getParcelable("pendingJob");}
    @Override protected void onResume(){
        super.onResume();
        resumed=true;
        if(pendingSmallNext!=null){
            Runnable next=pendingSmallNext;VideoData expected=pendingSmallVideo;
            pendingSmallNext=null;pendingSmallVideo=null;
            if(data==expected)next.run();
        }
        PackJob.restore(this);
        int src=live==null?prefs.getInt("liveLang",3):liveLang;
        int dst=live==null?prefs.getInt("liveTarget",1):liveTarget;
        if(prefs.getBoolean("direct15",true)&&((dst==1&&(src==3||src==0))||
            (prefs.getInt("target",1)==1&&(lang==0||lang==3)))){
            File dir=JaKoPack.directory(getNoBackupFilesDir());
            if(JaKoPack.ready(dir)){if(!"llm".equals(prefs.getString("engine18","onnx")))JaKoOnnxTranslator.preload(dir);}
        }
        if(player!=null&&vlcView!=null&&!player.attached()){
            player.detachViews();
            player.attachViews(vlcView,null,true,false);
            player.setVideoScale(scales[scale]);
            if(loaded && !atEnd && position>0)player.setTime(position);
        }
        if(waiting)pace("");
        h.removeCallbacks(refresh);h.post(refresh);bars();
    }
    @Override protected void onPause(){resumed=false;if(live!=null)liveUI();h.removeCallbacks(refresh);remember();super.onPause();}
    @Override protected void onStop(){
        if(player!=null){
            if(player.isPlaying())player.pause();
            player.detachViews();
        }
        super.onStop();
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(CaptionStatus.trim(level))LlamaTranslator.trim();
        if(CaptionStatus.trim(level)&&live==null&&(CaptionService.current==null||CaptionService.current.done))JaKoOnnxTranslator.trim();
    }
    @Override protected void onDestroy(){
        stopSmall=true;h.removeCallbacksAndMessages(null);closePlayer();if(vlc!=null){vlc.release();vlc=null;}io.shutdownNow();super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(locked){unlock();return;}
        if(full){toggleFull();return;}
        if(data!=null){home();return;}
        super.onBackPressed();
    }
    @Override public void onConfigurationChanged(Configuration c){
        super.onConfigurationChanged(c);
        if(data!=null&&stage!=null){
            fit(c.orientation==Configuration.ORIENTATION_LANDSCAPE);
            if(!full && getRequestedOrientation()==ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
        else if(data==null&&!opening)home();
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused)bars();}
    void bars(){
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController c=getWindow().getInsetsController();if(c==null)return;
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            if(full)c.hide(WindowInsets.Type.systemBars());else c.show(WindowInsets.Type.systemBars());
        }else getWindow().getDecorView().setSystemUiVisibility(full?5894:1792);
        applyInsets();
    }
    boolean wide(){return getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;}
    void home(){
        closePlayer();full=locked=false;opening=false;data=null;stage=null;bars();
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        root.removeAllViews();
        ScrollView sc=layer(root,new ScrollView(this),MATCH_PARENT,MATCH_PARENT,CENTER);sc.setFillViewport(true);
        LinearLayout outer=col();outer.setGravity(CENTER_HORIZONTAL);sc.addView(outer);pad(outer,18,5,30);
        LinearLayout main=put(outer,col(),Math.min(538,Math.max(246,getResources().getConfiguration().screenWidthDp-38)),WRAP_CONTENT);
        LinearLayout bar=put(main,row(),MATCH_PARENT,64);
        ImageView icon=put(bar,new ImageView(this),31,31);icon.setImageResource(R.drawable.ic_app);gap(bar,10);
        put(bar,one("모아플레이",21,FG,true),0,MATCH_PARENT,1);
        put(bar,glyph("tune",SUB,23,"일한 번역 설정",this::jaSettings),44,44);
        put(bar,glyph("info",SUB,23,"사용법과 앱 정보",this::help),42,44);
        homeJob=put(main,btn("",14,MINT,0xff133534,14,()->{Work w=CaptionService.current;if(w!=null)select(w.uri);}),MATCH_PARENT,46);
        homeJob.setVisibility(View.GONE);gap(main,10);
        // A fill-viewport ScrollView may pass the full remaining height to a background view.
        // Fix the illustration height while leaving room for the system font scale.
        int heroHeight=188+Math.round(99*Math.max(0f,getResources().getConfiguration().fontScale-1f));
        FrameLayout hero=put(main,new FrameLayout(this),MATCH_PARENT,heroHeight);
        hero.setBackground(box(CARD,23));hero.setClipToOutline(true);hero.setMinimumHeight(d(182));
        layer(hero,new Dusk(this),MATCH_PARENT,MATCH_PARENT,CENTER);
        LinearLayout copy=layer(hero,col(),MATCH_PARENT,WRAP_CONTENT,START|CENTER_VERTICAL);pad(copy,20,18,16);
        TextView tag=put(copy,one("日本語    →    한국어",13,MINT,true),MATCH_PARENT,WRAP_CONTENT);tag.setLetterSpacing(.04f);
        gap(copy,10);
        TextView titleText=put(copy,txt("일본어 영상에\n한국어 자막을",23,FG,true),MATCH_PARENT,WRAP_CONTENT);
        titleText.setShadowLayer(d(3),0,d(1),0x60000000);gap(copy,12);
        TextView demo=put(copy,btn("▶   예제로 체험하기",13,FG,0xa9333e55,22,()->select(CaptionService.JAPAN)),WRAP_CONTENT,42);
        pad(demo,14,0,0);
        gap(main,12);
        LinearLayout quick=put(main,row(),MATCH_PARENT,55);
        put(quick,primary("실시간 번역",()->pick(JP_LIVE)),0,MATCH_PARENT,1);gap(quick,10);
        put(quick,btn("자막 만들기",16,FG,SURF,15,()->pick(JP_CREATE)),0,MATCH_PARENT,1);
        gap(main,12);
        LinearLayout enginePanel=put(main,row(),MATCH_PARENT,72);pad(enginePanel,14,0,0);tap(enginePanel,box(CARD,16),16,this::jaSettings);
        put(enginePanel,glyph("wave",MINT,22,"음성",null),28,42);gap(enginePanel,12);
        LinearLayout engineInfo=put(enginePanel,col(),0,WRAP_CONTENT,1);
        put(engineInfo,one("일한 번역 설정",15,FG,true),MATCH_PARENT,23);
        homePack=put(engineInfo,one("",12,SUB,false),MATCH_PARENT,22);
        put(enginePanel,glyph("next",DIM,17,"설정",null),22,40);
        gap(main,8);
        LinearLayout more=put(main,row(),MATCH_PARENT,49);
        put(more,glyph("folder",LIT,20,"파일",null),32,42);
        put(more,one("영상 열기",15,FG,true),0,MATCH_PARENT,1);
        tap(more,null,12,this::chooseVideo);
        put(more,btn("인식 언어   "+LANG[lang]+"  ▾",13,SUB,0,10,()->options("영상 속 음성 언어",LANG,lang,i->{selectLang(i);home();})),WRAP_CONTENT,44);
        gap(main,6);
        View hr=put(main,new View(this),MATCH_PARENT,1);hr.setBackgroundColor(EDGE);gap(main,9);
        LinearLayout rec=put(main,row(),MATCH_PARENT,43);
        put(rec,one("최근 영상",18,FG,true),0,43,1);
        JSONArray recent=recent();
        if(recent.length()>0)put(rec,btn("기록 지우기",12,SUB,0,10,()->confirm("최근 기록 지우기","영상 파일과 저장한 자막은 그대로 유지됩니다.","기록 지우기",()->{prefs.edit().remove("recent").apply();home();})),WRAP_CONTENT,42);
        if(recent.length()==0){
            LinearLayout blank=put(main,col(),MATCH_PARENT,WRAP_CONTENT);blank.setGravity(CENTER_HORIZONTAL);pad(blank,6,19,24);
            put(blank,glyph("clock",DIM,29,"최근 재생",null),48,43);
            TextView none=put(blank,txt("열어 본 영상을 여기서 이어 볼 수 있어요.",14,SUB,false),MATCH_PARENT,WRAP_CONTENT);none.setGravity(CENTER);pad(none,0,7,0);
        }
        for(int i=0;i<recent.length();i++)try{
            JSONObject item=recent.getJSONObject(i);Uri u=Uri.parse(item.getString("uri"));String title=item.getString("title");
            String key=SegmentCache.key(this,u);long pos=prefs.getLong(key+"-pos",0);long len=prefs.getLong(key+"-len",0);
            LinearLayout entry=put(main,row(),MATCH_PARENT,76);tap(entry,null,13,()->open(u,title));
            FrameLayout frame=put(entry,new FrameLayout(this),90,54);frame.setBackground(box(SURF,10));frame.setClipToOutline(true);gap(entry,13);
            layer(frame,glyph("play",LIT,18,"재생",null),MATCH_PARENT,MATCH_PARENT,CENTER);
            ImageView art=layer(frame,new ImageView(this),MATCH_PARENT,MATCH_PARENT,CENTER);art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            loadThumbnail(art,u,key);
            if(len>0 && pos>0){View p=layer(frame,new View(this),Math.max(2,(int)(90*Math.min(1.0,pos/(double)len))),3,START|BOTTOM);p.setBackgroundColor(ACC);}
            LinearLayout info=put(entry,col(),0,WRAP_CONTENT,1);
            put(info,one(title+(prefs.getBoolean("broken."+id(u.toString()),false)?" · 다시 선택 필요":""),15,FG,true),MATCH_PARENT,23);gap(info,4);
            boolean has=CaptionService.file(this,u).exists()||CaptionService.partial(this,u).exists();
            put(info,one((pos>2000?clock(pos)+"부터":"처음부터")+(len>0?"  /  "+clock(len):"")+(has?"     자막 있음":""),12,has?MINT:SUB,false),MATCH_PARENT,20);
            put(entry,glyph("next",DIM,20,"이어 보기",null),27,44);
        }catch(Exception ignored){}
        gap(main,18);View divider=put(main,new View(this),MATCH_PARENT,1);divider.setBackgroundColor(CARD);
        TextView f=put(main,txt("기기 내 AI   ·   광고 없음   ·   로그인 없음",12,DIM,false),MATCH_PARENT,56);f.setGravity(CENTER);
        watchWork();
    }
    void loadThumbnail(ImageView v,Uri uri,String key){
        io.execute(()->{
            File f=new File(getCacheDir(),key+".jpg");Bitmap b=BitmapFactory.decodeFile(f.toString());
            if(b==null){
                MediaMetadataRetriever r=new MediaMetadataRetriever();
                try{r.setDataSource(this,uri);b=r.getScaledFrameAtTime(1000000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,264,156);
                    if(b!=null)try(OutputStream stream=new FileOutputStream(f)){b.compress(Bitmap.CompressFormat.JPEG,84,stream);}
                }catch(Throwable ignored){}finally{try{r.release();}catch(Exception ignored){}}
            }
            Bitmap thumb=b;if(thumb!=null)h.post(()->{if(v.isAttachedToWindow())v.setImageBitmap(thumb);});
        });
    }
    int jpModel(){return SmallModel.SMALL.ready(this)&&prefs.getBoolean("preferSmall18",true)?1:0;}
    String modelSummary(){
        String audio=fetching.get()?fetchProgress:jpModel()==1?"Small 인식":"Base 인식(정확도 낮음)";
        String mt=!prefs.getBoolean("direct15",true)?"ML Kit":JaKoPack.ready(JaKoPack.directory(getNoBackupFilesDir()))?"ONNX 준비됨":PackJob.state.isEmpty()?"전용 모델 받기":"일한 모델 "+PackJob.state;
        if("llm".equals(prefs.getString("engine18","onnx")))mt=LlamaPack.ready(LlamaPack.directory(getNoBackupFilesDir()))?"LLM · 일괄":"LLM 미설치 · "+mt;
        if(OnlineKey.enabled(prefs,false))mt=OnlineKey.openError.isEmpty()?"온라인 · 일괄":"온라인 키 오류 · 다시 입력";
        return audio+"  ·  "+mt;
    }
    void changeDual(){
        dual=!dual;prefs.edit().putBoolean("dual18",dual).apply();
        if(data!=null&&adapter!=null){paintSourceToggle();adapter.notifyDataSetChanged();}
    }
    void paintSourceToggle(){
        if(sourceToggle==null)return;
        sourceToggle.setText(dual?"원문 켬":"원문 끔");sourceToggle.setSelected(dual);
        sourceToggle.setTextColor(dual?MINT:SUB);
        sourceToggle.setContentDescription(dual?"목록에서 일본어 원문 숨기기":"목록에 일본어 원문 표시");
    }
    void llmSettings(Sheet sh){
        File dir=LlamaPack.directory(getNoBackupFilesDir());
        boolean ready=LlamaPack.ready(dir);
        sh.desc("Hy-MT2는 전체 자막·미리보기 전용입니다. 실시간은 기기 번역 또는 별도 동의한 온라인 번역을 사용합니다.");
        int[] engine={"llm".equals(prefs.getString("engine18","onnx"))?1:0};
        LinearLayout engineBar=put(sh.body,row(),MATCH_PARENT,48);
        choices(engineBar,new String[]{"빠른 번역(ONNX)","고품질 번역(LLM)"},engine,
            ()->prefs.edit().putString("engine18",engine[0]==1?"llm":"onnx").apply());
        sh.desc("온라인이 켜져 있으면 먼저 사용합니다. LLM 미설치 또는 실패 시 기존 번역으로 전환합니다. 실시간은 설정에 따라 기기 또는 온라인으로 번역합니다.");
        TextView getLlm=put(sh.body,btn(ready?"Hy-MT2 설치됨":"고품질 번역(LLM) 받기 · 약 1.1GB",14,MINT,SURF,12,()->{}),MATCH_PARENT,49);
        getLlm.setEnabled(!ready);
        getLlm.setOnClickListener(v->{
            if(ready||fetching.get())return;
            confirm("Hy-MT2 다운로드",downloadWarning("약 1.1GB")+" 설치 후 기기 고품질 번역을 선택합니다.","계속 받기",()->{
                if(!fetching.compareAndSet(false,true)){toast("다른 다운로드가 진행 중입니다.");return;}
                getLlm.setEnabled(false);fetchProgress="Hy-MT2 연결 중";stopSmall=false;
                io.execute(()->{
                    try{LlamaPack.get(dir,m->fetchProgress=m,()->stopSmall);prefs.edit().putString("engine18","llm").apply();h.post(()->{getLlm.setText("Hy-MT2 설치됨");engine[0]=1;paintChoices(engineBar,1);toast("Hy-MT2 설치 완료 · 고품질 번역으로 전환됨");});}
                    catch(Exception e){h.post(()->{getLlm.setEnabled(true);toast(stopSmall?"중지했습니다. 다음에 이어받습니다.":"저장 공간과 연결을 확인하세요.");});}
                    finally{fetching.set(false);}
                });

            });
        });
        engineBar.post(new Runnable(){public void run(){
            if(!sh.dia.isShowing())return;
            int selected="llm".equals(prefs.getString("engine18","onnx"))?1:0;
            if(engine[0]!=selected){engine[0]=selected;paintChoices(engineBar,selected);}
            engineBar.postDelayed(this,500);
        }});
        sh.desc("자막 말투 · Hy-MT2, GPT, Gemini에 적용");
        int[] style={prefs.getInt("talk18",0)};
        choices(put(sh.body,row(),MATCH_PARENT,46),new String[]{"자동","해요체","반말"},style,()->prefs.edit().putInt("talk18",style[0]).apply());
    }
    static final String[] providers={"Google Cloud v2 / v3","DeepL","GPT · OpenAI","Gemini","Perplexity","Groq 무료 (GPT-OSS)"};
    void testConnection(OnlineTranslator tr){
        if(tr==null){toast("키를 다시 입력하세요.");return;}
        toast("일본어 예문으로 연결 확인 중");
        new Thread(()->{
            long start=android.os.SystemClock.elapsedRealtime();
            tr.testOnly=true;
            String out=tr.translate("ja","こんにちは");
            String info=(android.os.SystemClock.elapsedRealtime()-start)+" ms · "+(tr.httpCode>0?"HTTP "+tr.httpCode:"응답 없음")+" · "+(tr.provider==3?"추론 "+tr.thoughts+"토큰 · ":"")+(tr.modelUsed.isEmpty()?tr.modelId():tr.modelUsed)
                +(tr.provider==3?"\nmodelVersion · "+(tr.resolved.isEmpty()?"미제공":tr.resolved):"");
            String result=out==null?tr.problem()+(tr.detail.isEmpty()?"":" · "+tr.detail):
                out.matches("(?s).*[가-힣].*")?"연결 성공 · こんにちは → "+out.replace(tr.key,"***"):"연결됨 · 한국어 응답 확인 필요";
            prefs.edit().putString("test198."+tr.provider,out==null?tr.problem():"연결 성공").apply();
            tr.close();
            h.post(()->{if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle("연결 테스트").setMessage(info+"\n"+result+(tr.provider==3?"\n결제 등급(무료/유료)은 Google AI Studio API 키 화면에서 확인하세요.":"")).setPositiveButton("확인",null).show();});
        },"moa-test").start();
    }
    void onlineSetup(boolean realtime,Runnable changed){
        new AlertDialog.Builder(this).setTitle("번역 서비스 선택").setItems(providers,(d,i)->keyEditor(realtime,i,true,changed)).show();
    }
    void keyEditor(boolean realtime,int i,boolean activate,Runnable changed){
            LinearLayout box=col();pad(box,22,8,8);
            EditText secret=new EditText(this),id=new EditText(this);
            secret.setHint(i==0?"v2 API 키 또는 v3 OAuth 토큰":"API 키");
            secret.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            secret.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            secret.setSaveEnabled(false);box.addView(secret);
            box.addView(txt((i==3?"Google AI Studio → API 키에서 복사":i==1?"DeepL 계정 → API 키에서 복사 · Developer 무료 크레딧 확인":"인증 정보 입력")+"\n저장 시 예문 こんにちは로 1회 연결 테스트합니다.",13,SUB,false));
            if(OnlineTranslator.chat(i)){
                id.setHint("모델 ID · 기본 "+OnlineTranslator.chatModel(i));id.setText(prefs.getString("project19."+i,""));
                put(box,txt(serviceNote(i),12,SUB,false),MATCH_PARENT,WRAP_CONTENT);box.addView(id);
            }
            if(i==0||i==3){
                id.setHint(i==0?"v2는 비워 두세요 · v3 프로젝트 ID":"Gemini 모델 ID");
                if(i==3){
                    id.setHint("자동 선택 (권장)");id.setText(OnlineKey.model(prefs,realtime));
                    put(box,txt("모델 ID를 비워두면 키로 사용할 수 있는 Flash 모델을 자동 선택합니다. 저장 후 모델 변경에서 목록을 확인하세요.",12,SUB,false),MATCH_PARENT,WRAP_CONTENT);
                }else put(box,txt("API 키는 프로젝트 ID 없이 v2에서 사용하세요. v3는 프로젝트 ID와 OAuth 토큰이 모두 필요합니다.",12,SUB,false),MATCH_PARENT,WRAP_CONTENT);
                box.addView(id);
            }
            ScrollView scroll=new ScrollView(this);scroll.addView(box);
            AlertDialog dialog=new AlertDialog.Builder(this).setTitle(providers[i]).setView(scroll).setNegativeButton("취소",null)
                .setNeutralButton("연결 테스트",null).setPositiveButton(activate?"저장 및 켜기":"저장 및 테스트",null).show();
            View.OnClickListener submit=v->{
                String k=secret.getText().toString().trim(),model=id.getText().toString().trim();
                if(k.isEmpty()||k.matches("(?s).*\\s.*")||i==0&&!model.isEmpty()&&!model.matches("[a-zA-Z0-9-]+")||i==3&&!model.isEmpty()&&!model.matches("gemini-[a-zA-Z0-9._-]{1,70}")||OnlineTranslator.chat(i)&&!model.isEmpty()&&!model.matches("[a-zA-Z0-9._/:-]{1,90}")||!model.isEmpty()&&model.contains(k)){
                    toast("키와 프로젝트 또는 모델 ID를 확인하세요.");return;
                }
                if(v==dialog.getButton(-3)){OnlineTranslator test=new OnlineTranslator(i,k,model,0,Collections.emptyMap(),()->isDestroyed());test.batchMode=!realtime;testConnection(test);return;}
                try{
                    OnlineKey.save(prefs,i,k,model,realtime);secret.setText("");dialog.dismiss();
                    // A second key must not switch the mode the user already chose.
                    if(activate&&!OnlineKey.enabled(prefs,realtime))selectService(realtime,i);
                    else if(activate)toast("키만 저장했습니다 · 지금 모드는 그대로 유지합니다.");
                    changed.run();if(!activate&&i==5&&!OnlineKey.assists(prefs,i))askAssist(i);
                    testConnection(OnlineKey.open(prefs,()->isDestroyed(),Collections.emptyMap(),realtime,i));
                }catch(Exception e){toast("인증 정보를 저장하지 못했습니다.");}
            };
            dialog.getButton(-3).setOnClickListener(submit);dialog.getButton(-1).setOnClickListener(submit);
    }
    void consent(boolean realtime,Runnable next){
        confirm((realtime?"실시간":"전체 생성·미리보기")+" 온라인 번역에 동의하시나요?",
            "일본어 대사를 한국어로 번역하려고 장면별로 전송합니다. 영어와 중국어는 처음 쓸 때 따로 묻습니다. Google Cloud에는 문장만, DeepL에는 직전 최대 8줄의 문맥도, GPT·Gemini에는 관련 용어·말투도 보냅니다. 영상 화면·파일명·URI는 보내지 않습니다. 음성은 음성 기능에 별도 동의한 경우에만 구간별로 Gemini에 보냅니다. 서비스 요금이 발생할 수 있습니다. 키는 암호화해 저장하며 저장하면 이 모드가 켜집니다. 키는 서비스별로 저장합니다. 이 모드에서 선택한 서비스를 사용합니다. DeepL은 남은 글자 수를 조회합니다. Gemini는 사용 가능한 모델 목록을 확인하고 지정 모델을 사용할 수 없으면 다른 Flash 모델을 시도합니다. 연결 테스트는 예문 こんにちは를 보냅니다.","동의하고 계속",next);
    }
    static String serviceNote(int n){
        return n==5?"공개 모델 GPT-OSS를 Groq에서 실행합니다. 무료 등급이 있고 안내된 한도는 분당 10회, 하루 100회입니다(2026.12 기준). 정확한 한도는 Groq 콘솔에서 확인하세요.":
            n==4?"API 사용량만큼 요금이 부과됩니다. Perplexity 구독과 별개입니다. 웹 검색 없이 번역만 요청합니다. 단가와 크레딧은 Perplexity API 콘솔에서 확인하세요.":
            n==2?"API 사용량만큼 요금이 부과됩니다. ChatGPT 구독과 별개이며 크레딧은 OpenAI 계정에서 확인하세요.":"고급 설정에서 사용할 서비스를 선택하세요.";
    }
    void assistSwitch(Sheet sh,int n){
        CheckBox b=put(sh.body,new CheckBox(this),MATCH_PARENT,WRAP_CONTENT);b.setTextColor(FG);
        b.setText("Gemini와 병행 · 늦거나 실패한 장면만");
        watchSheet(sh,()->{b.setVisibility(OnlineKey.has(prefs,n)?View.VISIBLE:View.GONE);b.setChecked(OnlineKey.assists(prefs,n));});
        b.setOnClickListener(v->{
            if(!b.isChecked()){prefs.edit().putBoolean("assist200."+n,false).apply();return;}
            b.setChecked(false);askAssist(n);
        });
    }
    // Groq used to be hidden two sheets deep. This row keeps it next to the modes.
    void groqRow(Sheet sh){
        TextView row=put(sh.body,btn("",14,FG,SURF,12,()->{
            if(!OnlineKey.has(prefs,5))keyEditor(true,5,false,()->{});
            else if(OnlineKey.assists(prefs,5))prefs.edit().putBoolean("assist200.5",false).apply();
            else askAssist(5);
        }),MATCH_PARENT,46);
        TextView info=put(sh.body,txt("",13,SUB,false),MATCH_PARENT,WRAP_CONTENT);
        watchSheet(sh,()->{
            boolean has=OnlineKey.has(prefs,5),on=OnlineKey.assists(prefs,5),first="groq".equals(prefs.getString("liveMode198",""));
            row.setVisibility(first?View.GONE:View.VISIBLE);info.setVisibility(first?View.GONE:View.VISIBLE);
            row.setText(!has?"Groq 무료 AI 병행 · 키 연결하기  ›":on?"Groq 무료 AI 병행 · 켜짐 ✓":"Groq 무료 AI 병행 · 꺼짐 (눌러서 켜기)");
            row.setTextColor(on?MINT:FG);
            info.setText(on?"자동 모드 순서 · "+chain():"켜면 자동 모드에서 Gemini가 늦거나 막힌 장면을 DeepL보다 먼저 맡습니다.");
        });
    }
    String chain(){
        StringBuilder s=new StringBuilder("Gemini");
        for(int n:OnlineTranslator.ASSIST)if(OnlineKey.assists(prefs,n))s.append(" → ").append(OnlineTranslator.NAMES[n]);
        if(OnlineKey.has(prefs,1)&&!prefs.getBoolean("protect199",false))s.append(" → DeepL");
        return s+" → 기기";
    }
    void askAssist(int n){
            confirm(providers[n]+" 병행에 동의하시나요?","Gemini가 늦거나 오류·한도에 걸린 장면의 대사, 앞뒤 문맥, 화자 추정값, 관련 용어와 말투를 "+providers[n]+"에 보냅니다. DeepL보다 먼저 사용하므로 DeepL 크레딧을 아낍니다. 영상 화면·음성·파일명·URI는 보내지 않습니다. "+serviceNote(n),
                "동의하고 켜기",()->prefs.edit().putBoolean("assist200."+n,true).apply());
    }
    String providerLabel(boolean live){
        if(OnlineKey.dual(prefs,live))return OnlineKey.primary(prefs,live)==1?"DeepL → Gemini":"Gemini → DeepL";
        return providers[OnlineKey.primary(prefs,live)];
    }
    void styleControls(Sheet sh){
        sh.desc("말투 · Gemini와 GPT, 일괄 생성의 Hy-MT2에 적용");
        int[] style={prefs.getInt("talk18",0)};
        choices(put(sh.body,row(),MATCH_PARENT,46),new String[]{"자동","해요체","반말"},style,
            ()->prefs.edit().putInt("talk18",style[0]).apply());
        sh.desc("자동은 화자의 존댓말과 반말을 따라갑니다.");
    }
    void watchSheet(Sheet sh,Runnable draw){
        draw.run();
        sh.body.post(new Runnable(){public void run(){
            if(!sh.dia.isShowing())return;
            draw.run();sh.body.postDelayed(this,400);
        }});
    }
    void enableOnline(boolean realtime,Runnable changed){
        consent(realtime,()->{
            if(!prefs.getBoolean("online19",false)||!OnlineKey.openError.isEmpty())onlineSetup(realtime,changed);
            else{
                prefs.edit().putBoolean(realtime?"textLive198":"job198",true).apply();
                changed.run();
            }
        });
    }
    void onlineSwitch(Sheet sh,boolean realtime){
        CheckBox b=put(sh.body,new CheckBox(this),MATCH_PARENT,WRAP_CONTENT);
        b.setTextColor(FG);
        Runnable draw=()->{
            String name=(realtime?"실시간 자막":"AI 자막 생성")+" · "+(prefs.getBoolean("online19",false)?providerLabel(realtime):"온라인 AI");
            if(!name.contentEquals(b.getText()))b.setText(name);
            b.setChecked(OnlineKey.enabled(prefs,realtime));
        };
        watchSheet(sh,draw);
        b.setOnClickListener(v->{
            if(b.isChecked()){b.setChecked(false);enableOnline(realtime,draw);}
            else {
                android.content.SharedPreferences.Editor e=prefs.edit().putBoolean(realtime?"textLive198":"job198",false);
                e.putBoolean(realtime?"dualText198":"dualJob198",false);if(realtime)e.putBoolean("voice198",false).putString("liveMode198","offline");
                e.apply();
            }
        });
    }
    void selectGemini(boolean live){
        toast("사용 가능한 Gemini 모델 확인 중");
        new Thread(()->{
            List<String> ids=new ArrayList<>();ids.add("자동 (권장)");
            try(OnlineTranslator tr=OnlineKey.open(prefs,()->isDestroyed(),Collections.emptyMap(),live,3)){
                if(tr==null||tr.provider!=3)return;
                for(String id:tr.models())if(id.contains("flash")&&!id.matches(".*(image|audio|tts|live|robotics).*"))ids.add(id);
            }catch(Exception e){h.post(()->toast("목록을 불러오지 못했습니다. 연결 테스트를 확인하세요."));}
            h.post(()->{
                if(isFinishing()||isDestroyed())return;
                new AlertDialog.Builder(this).setTitle("Gemini 모델 변경 · 키 유지").setItems(ids.toArray(new String[0]),(dialog,i)->{
                    try{OnlineKey.changeModel(prefs,i==0?"":ids.get(i),live);toast("모델 변경 · "+ids.get(i));}
                    catch(Exception ex){toast("키 확인 실패 · 기존 설정을 유지합니다.");}
                }).show();
            });
        },"Moa-models").start();
    }
    void savedKeys(boolean realtime,boolean testing){
        List<Integer> indexes=new ArrayList<>();List<String> labels=new ArrayList<>();
        for(int i=0;i<providers.length;i++)if(OnlineKey.has(prefs,i)){indexes.add(i);labels.add(providers[i]);}
        if(indexes.isEmpty()){toast("키를 먼저 등록하세요.");return;}
        new AlertDialog.Builder(this).setTitle(testing?"연결 테스트 · 대체 없이 1회":"저장한 서비스로 전환").setItems(labels.toArray(new String[0]),(dialog,index)->{
            int n=indexes.get(index);
            if(testing){
                testConnection(OnlineKey.open(prefs,()->isDestroyed(),Collections.emptyMap(),realtime,n));
                return;
            }
            consent(realtime,()->selectService(realtime,n));
        }).show();
    }
    void costSettings(){
        LinearLayout box=col();pad(box,20,10,12);
        final String ledger=data==null?null:"bill196."+data.key;
        box.addView(txt(ledger==null?"영상을 열면 영상별 비용을 확인할 수 있습니다.":CostMeter.report(prefs.getString(ledger,"")),15,FG,false));
        box.addView(txt("USD 추정액 · 처리한 영상 시간 기준입니다. 반복 처리도 누적합니다. 무료 한도·기본료·세금은 제외합니다. 실패 응답 등 사용량 정보가 없으면 누락될 수 있습니다.",13,SUB,false));
        box.addView(txt("100만 토큰당 입력 / 음성 / 출력(추론 포함) / 캐시 단가를 공백으로 구분하세요. DeepL과 Google Cloud는 100만 자당 단가 하나를 입력하세요. 변경 후 처리분부터 적용합니다.",13,SUB,false));
        EditText[] fields=new EditText[CostMeter.MODELS.length];
        for(int i=0;i<fields.length;i++){
            box.addView(txt(CostMeter.MODELS[i],14,FG,false));
            EditText input=fields[i]=new EditText(this);input.setSingleLine();input.setTextColor(FG);input.setHintTextColor(SUB);
            String price=CostMeter.defaults(i);
            input.setHint(price.isEmpty()?"계약 단가 입력 · 미입력 시 미산정":"기본 "+price);
            input.setText(prefs.getString("rate196."+i,""));box.addView(input);
        }
        box.addView(txt("Gemini 표준 단가 기준 2026.12.20 · 3.6 Flash는 2027.1.1부터 예정 단가로 변경합니다. 빈칸은 기본 단가로 복원됩니다.",12,SUB,false));
        ScrollView view=new ScrollView(this);view.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("영상별 비용 · 단가 설정").setView(view)
            .setNegativeButton("닫기",null).setPositiveButton("저장",null).create();
        dialog.show();dialog.getButton(-1).setOnClickListener(v->{
            SharedPreferences.Editor e=prefs.edit();
            for(int i=0;i<fields.length;i++){
                String value=fields[i].getText().toString().trim();
                try{CostMeter.prices(i,value);}catch(IllegalArgumentException ex){fields[i].setError("단가를 확인하세요.");fields[i].requestFocus();return;}
                e.putString("rate196."+i,value);
            }
            e.apply();dialog.dismiss();
        });
    }
    String dualNotice(int order){
        return (order==1?"Gemini 결과가 재생 1.5초 전까지 없으면 곧 나올 문장만 DeepL에 보냅니다. 서버 오류와 분당 한도에도 곧 나올 문장만 보내고, 하루 한도에서는 20초 앞까지 보냅니다.":
            "실시간 텍스트를 DeepL에 보냅니다. 실패하거나 잔량이 5% 미만이면 Gemini에 보냅니다.")+
            " 음성 직접 번역을 별도로 켜면 Gemini가 먼저 처리합니다. 실패 구간은 기기에서 인식한 텍스트만 DeepL로 보냅니다.";
    }
    void onlineActions(Sheet sh,boolean realtime){
        CheckBox both=put(sh.body,new CheckBox(this),MATCH_PARENT,WRAP_CONTENT);
        both.setTextColor(FG);
        if(realtime){
            int[] order={OnlineKey.order(prefs)};
            LinearLayout strip=put(sh.body,row(),MATCH_PARENT,46);
            choices(strip,new String[]{"빠르게 · DeepL 우선","품질 · Gemini 우선"},order,()->{
                int next=order[0],old=OnlineKey.order(prefs);
                if(next==old)return;
                Runnable save=()->{
                    android.content.SharedPreferences.Editor edit=prefs.edit().putInt("order198",next);
                    if(OnlineKey.dual(prefs,true)&&!prefs.getBoolean("voice198",false))edit.putString("liveMode198",next==1?"auto":"fast");
                    edit.apply();
                    order[0]=next;paintChoices(strip,next);
                };
                if(!OnlineKey.dual(prefs,true)){save.run();return;}
                order[0]=old;paintChoices(strip,old);
                confirm("번역 순서를 바꿀까요?",dualNotice(next),"동의하고 변경",save);
            });
            watchSheet(sh,()->both.setText(OnlineKey.order(prefs)==1?"실시간 텍스트 · Gemini → DeepL":"실시간 텍스트 · DeepL → Gemini"));
        }else both.setText("일괄 장면 번역 · Gemini → DeepL");
        String flag=realtime?"dualText198":"dualJob198";
        both.setOnClickListener(v->{
            if(!both.isChecked()){prefs.edit().putBoolean(flag,false).apply();return;}
            both.setChecked(false);
            if(!OnlineKey.has(prefs,1)||!OnlineKey.has(prefs,3)){toast("아래에서 Gemini와 DeepL 키를 각각 등록하세요.");return;}
            confirm("두 서비스 사용에 동의하시나요?",(realtime?
                dualNotice(OnlineKey.order(prefs)):
                "일괄·미리보기에서 Gemini가 장면을 번역합니다. 429·503 오류 시 DeepL에 보냅니다.")+
                " 자막과 문맥(DeepL 최대 직전 8줄), Gemini에는 관련 용어·말투도 전송합니다. API 요금이 발생할 수 있습니다. DeepL 사용량도 조회합니다.",
                "동의하고 켜기",()->{android.content.SharedPreferences.Editor e=prefs.edit().putBoolean(flag,true).putBoolean(realtime?"textLive198":"job198",true);if(realtime&&!prefs.getBoolean("voice198",false))e.putString("liveMode198",OnlineKey.order(prefs)==1?"auto":"fast");e.apply();});
        });
        watchSheet(sh,()->both.setChecked(OnlineKey.dual(prefs,realtime)&&OnlineKey.enabled(prefs,realtime)));
        sh.desc("두 키를 저장한 뒤 모드별로 병행 사용을 켜세요. 키를 바꿔도 병행 설정은 유지됩니다.");
        put(sh.body,btn("저장한 서비스로 전환",14,FG,CARD,10,()->savedKeys(realtime,false)),MATCH_PARENT,44);
        put(sh.body,btn("영상별 비용 · 단가 설정",14,FG,CARD,10,this::costSettings),MATCH_PARENT,44);

        TextView modelButton=put(sh.body,btn("",14,MINT,SURF,10,()->selectGemini(realtime)),MATCH_PARENT,46);
        watchSheet(sh,()->{
            boolean show=OnlineKey.has(prefs,3);
            modelButton.setVisibility(show?View.VISIBLE:View.GONE);
            if(show){
                String id=OnlineKey.model(prefs,realtime);
                modelButton.setText((realtime?"실시간":"일괄")+" 모델 · "+(id.isEmpty()?realtime?"자동 Flash-Lite":"자동 Flash":id)+" ▼");
            }
        });
        put(sh.body,btn("서비스 · 모델 · API 키 설정",14,MINT,SURF,10,
            ()->consent(realtime,()->onlineSetup(realtime,()->{}))),MATCH_PARENT,44);
        LinearLayout bar=put(sh.body,row(),MATCH_PARENT,46);
        put(bar,btn("연결 테스트",14,FG,CARD,10,()->savedKeys(realtime,true)),0,44,1);
        put(bar,btn("저장 키 삭제",14,SUB,CARD,10,()->confirm("저장 키 삭제","두 모드의 온라인 번역을 끄고 모든 서비스의 저장 키를 지웁니다.","삭제",()->OnlineKey.clear(prefs))),0,44,1);
        watchSheet(sh,()->bar.setVisibility(prefs.getBoolean("online19",false)?View.VISIBLE:View.GONE));
    }
    void enginePicker(Sheet sh,boolean realtime){
        if(realtime){
            onlineSwitch(sh,true);
            onlineActions(sh,true);
            styleControls(sh);
            return;
        }
        RadioGroup group=put(sh.body,new RadioGroup(this),MATCH_PARENT,WRAP_CONTENT);
        String[] titles={"기기 빠른 번역 · ONNX","기기 고품질 · Hy-MT2","온라인 AI 번역 · Gemini / GPT / DeepL"};
        String[] info={"인터넷 없이 빠르게 번역합니다. 첫 설치는 필요합니다.","문맥과 말투를 반영하지만 처리 시간이 깁니다.","서비스에 자막을 보냅니다. API 요금이 발생할 수 있습니다."};
        RadioButton[] radios=new RadioButton[3];
        for(int i=0;i<3;i++){
            final int id=i;
            RadioButton b=radios[i]=new RadioButton(this);b.setId(View.generateViewId());
            b.setTextSize(15);b.setTextColor(FG);b.setText(titles[i]);
            b.setButtonTintList(android.content.res.ColorStateList.valueOf(MINT));
            group.addView(b,MATCH_PARENT,WRAP_CONTENT);
            TextView tip=txt(info[i],13,SUB,false);pad(tip,10,0,8);
            group.addView(tip,MATCH_PARENT,WRAP_CONTENT);
            b.setOnClickListener(v->{
                if(id==2){if(!OnlineKey.enabled(prefs,false))enableOnline(false,()->{});return;}
                if(id==1&&!LlamaPack.ready(LlamaPack.directory(getNoBackupFilesDir()))){
                    Sheet install=new Sheet("Hy-MT2 설치 후 선택");llmSettings(install);install.show();return;
                }
                prefs.edit().putBoolean("job198",false).putString("engine18",id==0?"onnx":"llm").putBoolean("direct15",true).apply();
            });
        }
        onlineActions(sh,false);
        watchSheet(sh,()->{
            int n=OnlineKey.enabled(prefs,false)?2:"llm".equals(prefs.getString("engine18","onnx"))?1:0;
            if(n==0&&!prefs.getBoolean("direct15",true))group.clearCheck();else group.check(radios[n].getId());
            String label=prefs.getBoolean("online19",false)?"온라인 AI 번역 · "+providerLabel(false):titles[2];
            if(!label.contentEquals(radios[2].getText()))radios[2].setText(label);
        });
    }
    void onlineSettings(Sheet sh){
        if(!OnlineKey.openError.isEmpty())sh.desc("온라인 키 오류 · 다시 입력하세요.");
        CheckBox diag=put(sh.body,new CheckBox(this),MATCH_PARENT,WRAP_CONTENT);
        diag.setText("번역 진단 기록 남기기 · 실시간 포함");diag.setTextColor(FG);
        diag.setChecked(prefs.getBoolean("diag19",false));
        diag.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("diag19",on).apply());
        TranslationLog.init(getFilesDir());
        sh.desc("기본은 꺼짐입니다. 켜면 작업 번호, 영상 시간, 사용한 엔진, 결과 코드, 처리 시간과 줄 수만 기록합니다. 대사와 번역문, 키, 파일 이름은 기록하지 않습니다. 이전 버전의 기록에는 대사가 있을 수 있으니 먼저 지워 주세요. 기기 내부에 최대 2MB까지 보관합니다.");
        sh.option("번역 진단 로그 내보내기 (텍스트 공유)",false,()->{
            String data=TranslationLog.dump(200000);
            if(data.isEmpty()){toast("기록이 없습니다.");return;}
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,data),null));
        });
        sh.option("번역 진단 기록 지우기",false,()->{TranslationLog.clear();toast("진단 기록을 삭제했습니다.");});
    }
    void jaSettings(){
        Sheet sh=new Sheet("일한 번역 설정");
        sh.option("저장공간",false,()->{
            Uri active=data==null?null:data.uri;
            long bytes=Cloud.clean(this,active,false,false);
            confirm(String.format(Locale.KOREA,"드라이브 임시 영상 %.3f GB 삭제",bytes/1e9),"재생 중이거나 자막 생성 중인 영상과 저장 자막은 유지합니다. 임시 영상은 7일 후 자동 정리합니다.","삭제",()->io.execute(()->{
                Cloud.clean(this,active,true,false);h.post(()->toast("임시 영상 정리 완료"));
            }));
        });
        sh.desc("모든 일본어 자막의 기본 번역·모델·사전 관리");
        put(sh.body,one("온라인 AI 번역 설정",16,MINT,true),MATCH_PARENT,36);
        sh.option("계정 연결",false,()->accounts(true,false));
        sh.option("일괄 번역 고급 설정",false,()->{Sheet sub=new Sheet("일괄 고급 설정");enginePicker(sub,false);sub.show();});
        sh.option("실시간 Gemini 모델 · DeepL 병행 설정",false,()->{
            Sheet sub=new Sheet("실시간 온라인 번역");
            onlineSwitch(sub,true);onlineActions(sub,true);sub.show();
        });
        sh.desc("서비스별 키는 두 모드에서 공유합니다. 모델과 병행 여부는 따로 선택할 수 있습니다.");
        sh.desc("홈의 두 바로가기는 일본어를 한국어로 번역합니다. 음성 인식은 Base가 빠르고 Small은 일본어 인식에 유리합니다. 번역에는 별도의 일한 모델을 사용합니다.");
        int[] quickModel={jpModel()};
        LinearLayout modes=put(sh.body,row(),MATCH_PARENT,46);
        choices(modes,new String[]{"빠르게  ·  Base","정확하게  ·  Small"},quickModel,()->prefs.edit().putBoolean("preferSmall18",quickModel[0]==1).apply());
        modes.setVisibility(SmallModel.SMALL.ready(this)?View.VISIBLE:View.GONE);
        TextView small=put(sh.body,btn("",14,MINT,SURF,12,()->{}),MATCH_PARENT,49);
        small.setOnClickListener(v->{
            if(fetching.get()){stopSmall=true;fetchProgress="중지 중";return;}
            if(SmallModel.SMALL.ready(this))return;
            confirm("Small 음성 인식 모델",downloadWarning("약 190MB"),"계속 받기",this::downloadSmall);
        });
        small.post(new Runnable(){public void run(){
            if(!sh.dia.isShowing())return;
            boolean ready=SmallModel.SMALL.ready(Main.this);
            if(ready&&modes.getVisibility()!=View.VISIBLE){
                quickModel[0]=jpModel();paintChoices(modes,quickModel[0]);modes.setVisibility(View.VISIBLE);
            }
            small.setVisibility(ready&&!fetching.get()?View.GONE:View.VISIBLE);
            small.setText(fetching.get()?fetchProgress+"   ·   중지":"고정확도 Small 받기  ·  190MB");
            small.setEnabled(!ready||fetching.get());small.postDelayed(this,500);
        }});
        gap(sh.body,8);
        sh.option("일한 전용 번역 모델 관리",false,()->{
            Sheet pack=new Sheet("일한 전용 번역");
            modelControls(pack,new int[]{3},new int[]{1},new int[]{0},true);pack.show();
        });
        sh.option(SmallModel.KOTOBA.ready(this)?"Kotoba 설치됨":"일본어 특화 Kotoba 받기 · 약 538MB",false,()->{
            if(!SmallModel.KOTOBA.ready(this))confirm("Kotoba 음성 인식",downloadWarning("약 538MB"),"계속 받기",()->downloadModel(SmallModel.KOTOBA,null));
        });
        sh.desc("Kotoba는 전체 자막 생성과 1분 테스트에서만 사용합니다.");
        llmSettings(sh);
        onlineSettings(sh);
        CheckBox phrases=put(sh.body,new CheckBox(this),MATCH_PARENT,48);
        phrases.setText("일본어 회화와 수량 표현 보정");phrases.setTextColor(FG);
        phrases.setChecked(prefs.getBoolean("phrases18",true));
        phrases.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("phrases18",on).apply());
        CheckBox src=put(sh.body,new CheckBox(this),MATCH_PARENT,48);
        src.setText("목록에서 일본어 원문 함께 보기");src.setTextColor(FG);src.setChecked(dual);
        src.setOnCheckedChangeListener((b,on)->{if(on!=dual)changeDual();});
        sh.desc("원문은 한국어 자막 아래에서 대조할 수 있습니다. 영상 화면과 내보낸 자막은 번역문을 유지합니다.");
        sh.option("내 표현 사전   "+lexiconSize()+"개",false,()->lexicon(null));
        sh.desc("사전과 회화 보정은 다음 자막 작업부터 적용됩니다. 다른 언어는 일반 영상 열기에서 선택하세요.");
        sh.show();
    }
    Runnable pendingSmallNext;
    VideoData pendingSmallVideo;
    boolean askSmall(Runnable next){
        if(SmallModel.SMALL.ready(this)||prefs.getBoolean("smallAsk18",false))return false;
        prefs.edit().putBoolean("smallAsk18",true).apply();
        VideoData expected=data;
        Runnable resume=()->{
            if(data!=expected||isDestroyed())return;
            if(resumed)next.run();else{pendingSmallNext=next;pendingSmallVideo=expected;}
        };
        new AlertDialog.Builder(this).setTitle("일본어 인식 정확도를 올릴까요?")
            .setMessage("내장 Base는 빠르지만 일본어에는 Small을 권장합니다. "+downloadWarning("약 190MB"))
            .setPositiveButton(PackJob.metered(this)?"계속 받기":"Small 받기(권장)",(d,i)->downloadModel(SmallModel.SMALL,resume))
            .setNegativeButton("Base로 시작",(d,i)->resume.run()).show();
        return true;
    }
    void downloadSmall(){downloadModel(SmallModel.SMALL,null);}
    void downloadModel(SmallModel which,Runnable after){
        if(!fetching.compareAndSet(false,true))return;

        stopSmall=false;fetchProgress=which.name+" 연결 중";
        io.execute(()->{
            try{
                which.get(getApplicationContext(),msg->fetchProgress=msg,()->stopSmall);
                if(which==SmallModel.SMALL)prefs.edit().putBoolean("preferSmall18",true).apply();
                h.post(()->{if(!isDestroyed())toast(which.name+" 설치 완료");if(after!=null)after.run();});
            }catch(Exception e){
                boolean stopped=stopSmall;
                h.post(()->{if(!isDestroyed())toast(stopped?"중지했습니다. 다음에 이어받을 수 있습니다.":"연결과 저장 공간을 확인한 후 다시 시도하세요.");});
            }finally{fetching.set(false);}
        });
    }
    int lexiconSize(){
        try{return JaKoPhrases.parse(prefs.getString("lex18","")).size();}catch(IllegalArgumentException e){return 0;}
    }
    void lexicon(Cue cue){
        Sheet sh=new Sheet("내 표현 사전");
        sh.desc("한 줄에 일본어 = 한국어 형식으로 입력하세요. 인식된 문장 전체가 일치할 때 우선 적용됩니다. 최대 300개까지 기기에 저장합니다.");
        EditText field=put(sh.body,new EditText(this),MATCH_PARENT,WRAP_CONTENT);
        field.setTextColor(FG);field.setTextSize(15);field.setHintTextColor(DIM);field.setHint("おかえり = 어서 와.\n先輩 = 선배님");
        field.setMinLines(4);field.setMaxLines(9);field.setGravity(TOP|START);
        String old=prefs.getString("lex18","");
        String value=old;
        if(cue!=null&&!cue.source.isEmpty()){
            String key=JaKoPhrases.key(cue.source);
            StringBuilder items=new StringBuilder();
            for(String line:old.split("\\n"))if(line.contains("=")&&!JaKoPhrases.key(line.substring(0,line.indexOf('='))).equals(key))items.append(line).append('\n');
            value=items+cue.source.replace('\n',' ')+" = "+cue.text.replace('\n',' ');
            sh.desc("긴 문장은 화면에서 여러 자막으로 나뉠 수 있습니다. 사전에는 원문 전체에 해당하는 번역을 입력하세요.");
        }
        field.setText(value);field.setSelection(value.length());gap(sh.body,12);
        put(sh.body,primary("사전 저장",()->{
            String lines=field.getText().toString().trim();
            try{
                int n=JaKoPhrases.parse(lines).size();
                prefs.edit().putString("lex18",lines).apply();
                sh.dia.dismiss();toast(n+"개 저장 · 다음 번역부터 적용합니다.");
            }catch(IllegalArgumentException e){field.setError(e.getMessage());}
        }),MATCH_PARENT,49);
        sh.show();
    }
    void help(){
        Sheet s=new Sheet("모아플레이  1.9.6");
        s.desc("실시간 번역은 영상을 선택하면 바로 일본어 대사를 번역합니다. 자막 만들기는 전체 영상이나 1분 테스트 (저장 안 함)를 선택할 수 있습니다. 내 표현 사전과 회화 보정은 일한 번역 설정에서 관리하세요.");
        s.option("한국어 자막 체험  ·  9초",false,()->select(CaptionService.SAMPLE));
        s.desc(CostMeter.summary());
        s.option("영상별 비용 · 단가 설정",false,this::costSettings);
        s.desc("영상 열기에서 파일을 고르세요. 갤러리나 내 파일에서 영상을 공유해도 됩니다.\n\n실시간 자막에서 언어를 고르고 스위치를 켜세요. 언어 버튼에서 음성 언어, 자막 언어와 모델을 선택하세요. 바로 재생은 자막을 기다리지 않고 재생합니다. 일본어 → 한국어 자막은 영상별로 저장되며 자막 설정에서 내보낼 수 있습니다.\n\nAI 자막 생성에서 말하는 언어와 분석 구간을 고르세요. 생성이 끝나면 문장을 눌러 이동하고 연필을 눌러 수정할 수 있습니다. 저장 버튼으로 SRT 또는 VTT 파일을 내보내세요.\n\n화면 양쪽 두 번 누르기  ·  10초 이동\n좌우로 밀기  ·  원하는 장면 찾기\n왼쪽 위아래  ·  화면 밝기\n오른쪽 위아래  ·  소리 크기\n\n실시간·일괄 온라인 번역은 각각 동의해야 켜집니다. Gemini 음성 모드에서 오류가 나면 해당 구간만 기기에서 처리하고 자동 복귀를 시도합니다. Gemini 음성 직접 번역을 별도로 켜면 영상에서 발화를 추정해 10~20초 단위로 압축 전송하며 API 요금이 발생할 수 있습니다. 선택한 서비스에 자막과 관련 문맥·용어·말투를 전송할 수 있습니다. 준비 중이거나 실패하면 Google ML Kit으로 번역합니다. 언어팩과 추가 모델은 첫 사용 시 다운로드합니다. SDK는 진단 정보를 전송할 수 있습니다. 음악이나 겹치는 대화는 틀릴 수 있습니다. 보호된 영상이나 일부 코덱은 지원되지 않습니다.");
        s.desc(JaKoOnnxTranslator.diagnostics()+"\n"+LlamaTranslator.diagnostics());
        if(!prefs.getBoolean("direct15",true))s.option("ONNX 메모리 캐시 비우기",false,this::clearOnnx);
        s.option("번역 SDK 라이선스",false,()->{
            try(InputStream in=getAssets().open("SDK-LICENSES.txt");ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] p=new byte[8192];int k;while((k=in.read(p))>0)out.write(p,0,k);
                Sheet n=new Sheet("번역 SDK 안내");n.desc(out.toString("UTF-8"));n.show();
            }catch(Exception e){toast("라이선스를 읽을 수 없습니다.");}
        });
        s.option("오픈소스 라이선스",false,()->{
            try(InputStream in=getAssets().open("NOTICES.txt");ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] p=new byte[8192];int k;while((k=in.read(p))>0)out.write(p,0,k);
                Sheet n=new Sheet("오픈소스 안내");n.desc(out.toString("UTF-8"));n.show();
            }catch(Exception e){toast("라이선스를 읽을 수 없습니다.");}
        });s.show();
    }
    JSONArray recent(){try{return new JSONArray(prefs.getString("recent","[]"));}catch(Exception e){return new JSONArray();}}
    void addHistory(){
        if(data==null||CaptionService.JAPAN.equals(data.uri)||CaptionService.SAMPLE.equals(data.uri)||!prefs.getBoolean("history",true))return;
        try{
            JSONArray old=recent(),items=new JSONArray();items.put(new JSONObject().put("uri",data.uri.toString()).put("title",data.title).put("mid",data.key));
            for(int i=0;i<old.length()&&items.length()<12;i++)if(!old.getJSONObject(i).optString("mid").equals(data.key)&&!old.getJSONObject(i).getString("uri").equals(data.uri.toString()))items.put(old.get(i));
            prefs.edit().putString("recent",items.toString()).apply();
        }catch(Exception ignored){}
    }
    void remember(){if(data!=null && loaded && duration>0)prefs.edit().putLong(data.key+"-pos",atEnd||duration-position<2500?0:position).putLong(data.key+"-len",duration).apply();}
    void chooseVideo(){pick(OPEN);}
    void pick(int code){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");if(code==SUBTITLE)i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,code);}catch(ActivityNotFoundException e){toast("기본 파일 앱을 열 수 없습니다.");}
    }
    void select(Uri u){
        if(CaptionService.JAPAN.equals(u)){
            prefs.edit().remove(id(u.toString())+"-pos").apply();
            requestOpen(u,"일본어 실시간 번역 체험",0,false,0,JP_LIVE);
            return;
        }
        if(CaptionService.SAMPLE.equals(u)){open(u,"한국어 자막 체험");return;}
        if(u==null||!"content".equals(u.getScheme())){toast("내 파일에서 영상을 선택해 주세요.");if(data==null)home();return;}
        open(u,null);
    }
    @Override protected void onActivityResult(int req,int result,Intent intent){
        super.onActivityResult(req,result,intent);
        if(result!=RESULT_OK||intent==null||intent.getData()==null){
            if(req==EXPORT&&exportName!=null){exportFile().delete();exportName=null;}
            return;
        }
        Uri u=intent.getData();
        if(req==JP_LIVE||req==JP_CREATE){requestOpen(u,null,0,false,-1,req);return;}
        if(req==OPEN){select(u);return;}
        if(req==SUBTITLE&&data!=null){
            VideoData target=data;
            io.execute(()->{
                try(InputStream in=getContentResolver().openInputStream(u)){
                    ArrayList<Cue> set=Subs.read(in);
                    if(set.isEmpty())throw new IOException("읽을 수 있는 자막이 없습니다. SRT, VTT, SMI, ASS를 선택하세요.");
                    h.post(()->{if(data==target)replaceWith(set,"외부 자막을 불러왔습니다.");});
                }catch(Exception e){h.post(()->toast("자막을 열 수 없습니다. SRT, VTT, SMI, ASS 형식을 확인하세요."));}
            });
        }
        if(req==EXPORT){
            if(exportName==null){toast("자막을 다시 저장해 주세요.");return;}
            final File tmp=exportFile();exportName=null;
            io.execute(()->{
                try(OutputStream out=getContentResolver().openOutputStream(u,"wt")){
                    java.nio.file.Files.copy(tmp.toPath(),out);out.flush();h.post(()->toast("자막 파일을 저장했습니다."));
                }catch(Exception e){h.post(()->toast("자막을 저장하지 못했습니다. 다른 폴더를 선택해 주세요."));}
                finally{tmp.delete();}
            });
        }
    }
    void closePlayer(){
        h.removeCallbacks(hideChip);movingChip=false;indicator.touched=indicator.errorUntil=0;indicator.error="";
        playerBack(false);
        requestSerial++;
        if(live!=null){live.stop();live=null;}
        waiting=false;priorLines=null;openCreate=false;
        remember();h.removeCallbacks(hide);h.removeCallbacks(hideInfo);
        if(player!=null){
            Playback p=player;player=null;p.setEventListener(null);
            try{p.release();}catch(Exception ignored){}
        }
        if(descriptor!=null)try{descriptor.close();}catch(IOException ignored){}
        descriptor=null;
        if(hasFocus){audio.abandonAudioFocusRequest(focus);hasFocus=false;}
        ready=loaded=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    static final String[] engines={"자동 선택","안드로이드 기본","VLC 하드웨어 가속","VLC 호환 재생"};
    int engine;boolean openCreate;
    boolean triedFallback;
    void open(Uri u,String title){
        requestOpen(u,title,0,false,-1,-1);
    }
    void requestOpen(Uri u,String title,int choice,boolean second,long jump,int startLang){
        if(!"content".equals(u.getScheme())&&!"file".equals(u.getScheme())){toast("파일 앱에서 다시 열어 주세요.");return;}
        int serial=++requestSerial;
        if(data==null&&root.getChildCount()==0){
            TextView loading=layer(root,txt("영상 여는 중…",16,FG,false),MATCH_PARENT,MATCH_PARENT,CENTER);
            loading.setGravity(CENTER);
        }
        io.execute(()->{
            String name=title;
            if(name==null){
                try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
                name=u.getLastPathSegment();
                try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(c!=null&&c.moveToFirst())name=c.getString(0);
                }catch(Exception ignored){}
            }
            String display=name==null?"선택한 영상":name;
            ProgressDialog[] progress={null};
            long[] last={-1000};
            try{
                ParcelFileDescriptor fd=Cloud.prepare(this,u,display,size->{
                    CompletableFuture<Boolean> ok=new CompletableFuture<>();
                    h.post(()->{
                        if(serial!=requestSerial||isDestroyed()){ok.complete(false);return;}
                        new AlertDialog.Builder(this).setTitle("모바일 데이터 사용")
                         .setMessage((size>0?String.format(Locale.KOREA,"약 %.3f GB",size/1e9):"크기를 알 수 없는 영상")+"를 모바일 데이터로 받습니다. 요금이 발생할 수 있습니다.")
                         .setPositiveButton("계속 받기",(dialog,n)->ok.complete(true)).setNegativeButton("취소",(dialog,n)->ok.complete(false))
                         .setOnCancelListener(dialog->ok.complete(false)).show();
                    });
                    try{while(serial==requestSerial){try{if(ok.get(250,TimeUnit.MILLISECONDS))return;break;}catch(TimeoutException wait){}}}catch(Exception ignored){}
                    throw new InterruptedIOException();
                },(bytes,total)->{
                    if(serial!=requestSerial)return false;
                    if(SystemClock.elapsedRealtime()-last[0]>250){
                        last[0]=SystemClock.elapsedRealtime();
                        h.post(()->{
                            if(serial!=requestSerial||isDestroyed())return;
                            if(progress[0]==null){
                                ProgressDialog dialog=progress[0]=new ProgressDialog(this);dialog.setTitle("드라이브에서 받는 중");
                                dialog.setButton(DialogInterface.BUTTON_NEGATIVE,"취소",(d,n)->dialog.cancel());
                                dialog.setOnCancelListener(d->{if(serial==requestSerial){requestSerial++;if(data==null)home();}});
                                dialog.setMessage("준비 중");dialog.show();
                            }
                            progress[0].setMessage(total>0?(100*bytes/total)+"%":bytes/1048576+" MB");
                        });
                    }
                    return true;
                });
                if(fd==null)throw new IOException();
                try{SegmentCache.attach(this,u,fd);}catch(Exception bad){fd.close();throw bad;}
                runOnUiThread(()->{
                    if(serial!=requestSerial||isDestroyed()||isFinishing()){try{fd.close();}catch(IOException ignored){}return;}
                    prefs.edit().remove("broken."+id(u.toString())).apply();
                    int impl=choice!=0?choice:prefs.getInt("engine",0);
                    if(impl==0)impl=CaptionService.JAPAN.equals(u)||CaptionService.SAMPLE.equals(u)||display.toLowerCase(Locale.ROOT).matches(".*[.](mp4|m4v|3gp|3gpp|mp3|aac)")?1:2;
                    attachFile(u,display,impl,second,fd,jump,startLang);
                });
            }catch(Exception ex){runOnUiThread(()->{
                if(serial!=requestSerial||isDestroyed())return;
                if(!(ex instanceof InterruptedIOException))prefs.edit().putBoolean("broken."+id(u.toString()),true).apply();
                if(data==null)home();
                if(ex instanceof InterruptedIOException)return;
                AlertDialog.Builder alert=new AlertDialog.Builder(this).setMessage(Transfer.reason(ex,Cloud.remote(u))).setNegativeButton("닫기",null);
                if(ex instanceof SecurityException)alert.setPositiveButton("다시 선택",(d,n)->pick(OPEN));
                else alert.setPositiveButton("다시 시도",(d,n)->requestOpen(u,title,choice,second,jump,startLang))
                    .setNeutralButton("다운로드 방법 보기",(d,n)->new AlertDialog.Builder(this).setMessage("드라이브 앱에서 ⋮ → 다운로드 후 동영상 열기 → 다운로드 폴더에서 열어 주세요.").setPositiveButton("확인",null).show());
                alert.show();
            });}finally{h.post(()->{if(progress[0]!=null)progress[0].dismiss();});}
        });
    }
    void attachFile(Uri u,String title,int choice,boolean second,ParcelFileDescriptor fd,long jump,int startLang){
        boolean sameSession=startLang>=0&&startLang<LANG.length&&data!=null&&u.equals(data.uri);
        int previousTarget=liveTarget,previousModel=liveModel;
        closePlayer();engine=choice;triedFallback=second;descriptor=fd;data=new VideoData(u,title);data.key=SegmentCache.key(this,u);
        opening=true;ready=atEnd=dragging=locked=mutedControls=false;highlight=-1;seenCount=-1;doneSeen=false;observed=null;awaiting=false;
        duration=prefs.getLong(data.key+"-len",0);position=jump>=0?jump:prefs.getLong(data.key+"-pos",0);pendingJump=position;
        delay=prefs.getLong(data.key+"-delay",0);skipUpdate=0;showSubs=true;
        File f=CaptionService.file(this,u),draft=CaptionService.partial(this,u);
        previewing=false;cues=Subs.load(f.isFile()?f:draft);Speech.paginate(cues);
        try{
            if(vlc==null && engine!=1){
                ArrayList<String> args=new ArrayList<>(Arrays.asList("--no-video-title-show","--no-sub-autodetect-file","--drop-late-frames","--no-osd","--audio-time-stretch"));
                vlc=new LibVLC(this,args);
            }
            player=new Playback(vlc,engine==1);
            buildPlayer();
            player.attachViews(vlcView,null,true,false);
            player.setVideoScale(scales[scale]);player.setEventListener(this::event);
            player.load(vlc,descriptor.getFileDescriptor(),engine==2,!cues.isEmpty());
            openCreate=startLang==JP_CREATE;startPlayback();opening=false;
            if(openCreate){
                VideoData expected=data;
                h.postDelayed(()->{if(data==expected&&openCreate&&resumed)offerJapanCreate();},2200);
            }
            else if(startLang==JP_LIVE){
                if(!Live.audioEnabled(prefs,"ja","ko")&&prefs.getInt("live192",-1)!=3&&askSmall(()->{if(live==null){liveLang=3;liveTarget=1;liveModel=prefs.getInt("live192",-1)==3?3:jpModel();liveUI();toggleLive();}}))return;
                liveLang=3;liveTarget=1;liveModel=prefs.getInt("live192",-1)==3?3:jpModel();
                liveUI();toggleLive();
            }else if(startLang>=0){
                if(sameSession){liveTarget=previousTarget;liveModel=previousModel;}
                liveLang=startLang;toggleLive();
            }
        }catch(Throwable e){
            android.util.Log.e("MoaPlay","Open failed",e);
            if(!second){requestOpen(u,title,choice==1?3:1,true,jump,startLang);return;}
            home();toast("재생기를 시작할 수 없습니다. 다른 영상을 열어 주세요.");
        }
    }
    void offerJapanCreate(){
        if(!openCreate||data==null||player==null||isFinishing()||isDestroyed()||!resumed)return;
        openCreate=false;
        if(player.isPlaying()||player.platform)player.pause();
        generate(true);
    }
    void event(int code){
        if(player==null||data==null)return;
        switch(code){
        case MediaPlayer.Event.Playing:
            boolean first=!loaded;loaded=ready=true;atEnd=false;
            long len=player.getLength();if(len>0)duration=len;
            if(first){
                addHistory();
                if(CaptionService.SAMPLE.equals(data.uri) && cues.isEmpty() && !busyHere())
                    toast("영상 아래 AI 자막 생성을 눌러 보세요.");
            }
            if(pendingJump>1000)player.setTime(pendingJump);
            pendingJump=-1;
            if(first){if(speed!=2)player.setRate(SPEEDS[speed]);if(!cues.isEmpty())player.setSpuTrack(-1);}
            play.change("pause",Color.WHITE);play.setContentDescription("일시정지");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if(first&&openCreate){offerJapanCreate();if(!openCreate)break;}
            if(first&&live!=null){
                player.setSpuTrack(-1);
                if(resumed&&(waiting||gate.hold(waitSync,false,live.done,true,position,live.until,duration,SystemClock.uptimeMillis()))){waiting=true;player.pause();liveUI();break;}
            }
            if(!resumed && !isChangingConfigurations())player.pause();else scheduleHide();
            break;
        case MediaPlayer.Event.Paused:
            play.change("play",Color.WHITE);play.setContentDescription("재생");setChrome(true);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);break;
        case MediaPlayer.Event.EndReached:
            atEnd=true;position=duration;positionUI();remember();
            play.change("play",Color.WHITE);play.setContentDescription("다시 재생");setChrome(true);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if(repeat)h.post(()->{if(player!=null&&atEnd)replay(0);});break;
        case MediaPlayer.Event.EncounteredError:
            ready=false;play.change("play",FG);setChrome(true);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if(!triedFallback){
                VideoData before=data;
                h.post(()->{if(data==before)requestOpen(before.uri,before.title,engine==1?3:1,true,position,openCreate?JP_CREATE:live==null?-1:liveLang);});
            }else toast("이 파일을 재생할 수 없습니다. 코덱이나 파일 손상을 확인해 주세요.");
            break;
        }
    }
    void startPlayback(){
        if(player==null)return;
        if(!hasFocus)hasFocus=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        player.play();
    }
    void replay(long t){
        if(data==null)return;
        Uri u=data.uri;String name=data.title;
        boolean active=live!=null;int keep=liveLang;
        requestOpen(u,name,engine,triedFallback,t,active?keep:-1);
    }
    void playPause(){
        if(player==null)return;
        if(waiting){waitSync=false;releaseWait();info("바로 재생 · 자막은 준비되는 대로 표시");return;}
        if(atEnd)replay(0);else if(player.isPlaying())player.pause();else startPlayback();
    }
    void seek(long t){
        if(player==null)return;
        t=Math.max(0,duration>0?Math.min(t,Math.max(0,duration-150)):t);
        if(atEnd){replay(t);return;}
        if(!ready)pendingJump=t;else player.setTime(t);
        skipUpdate=SystemClock.uptimeMillis()+440;position=t;
        if(live!=null){
            // Keep the job while its recognizer already covers the target: those scenes are on their way.
            gate.reset();gate.begin(SystemClock.uptimeMillis());
            if(t<live.from||t>live.heard&&!live.done)restartLive();
            else{live.update(t);liveUI();}
        }
        positionUI();updateSubtitle();scheduleHide();
    }
    void positionUI(){
        if(now==null)return;
        now.setText(clock(position));remaining.setText(clock(duration));if(!dragging)timeline.setProgress(duration<=0?0:(int)Math.min(10000,position*10000/duration));
    }
    void setChrome(boolean visible){
        mutedControls=!visible;
        if(controls==null)return;
        controls.setVisibility(visible&&!locked?View.VISIBLE:View.GONE);
        lock.setVisibility(visible&&locked?View.VISIBLE:View.GONE);
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)subtitle.getLayoutParams();
        lp.bottomMargin=d((visible&&!locked?49:full?25:11));subtitle.setLayoutParams(lp);
        if(visible)scheduleHide();
    }
    void scheduleHide(){h.removeCallbacks(hide);if(!dragging&&player!=null&&player.isPlaying())h.postDelayed(hide,3200);}
    void toggleFull(){
        if(!full && player!=null){
            if(player.portrait() && !wide()){fit(true);return;}
        }
        if(full){
            if(wide())setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            fit(false);
        }else{
            fit(true);
            if(!wide())setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
    }
    void fit(boolean value){
        if(stage==null||data==null)return;
        full=value;bars();
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)stage.getLayoutParams();
        int area=getResources().getConfiguration().screenHeightDp;
        lp.height=full?0:d(Math.max(186,Math.min(Math.round(getResources().getConfiguration().screenWidthDp*9f/16),Math.max(190,(int)(area*.43)))));
        lp.weight=full?1:0;stage.setLayoutParams(lp);lower.setVisibility(full?View.GONE:View.VISIBLE);
        controls.setPadding(d(full?24:3),d(full?5:0),d(full?24:3),d(full?6:0));
        expand.change(full?"exit":"full",FG);expand.setContentDescription(full?"전체화면 닫기":"전체화면");
        styleSub();setChrome(true);
    }
    void buildPlayer(){
        playerBack(true);
        root.removeAllViews();app=layer(root,col(),MATCH_PARENT,MATCH_PARENT,CENTER);
        stage=put(app,new FrameLayout(this),MATCH_PARENT,220);stage.setBackgroundColor(Color.BLACK);
        vlcView=layer(stage,new VLCVideoLayout(this),MATCH_PARENT,MATCH_PARENT,CENTER);
        subtitle=layer(stage,txt("",18,Color.WHITE,true),WRAP_CONTENT,WRAP_CONTENT,BOTTOM|CENTER_HORIZONTAL);
        subtitle.setGravity(CENTER);subtitle.setSingleLine(false);subtitle.setMaxLines(2);subtitle.setShadowLayer(d(3),0,d(1),Color.BLACK);subtitle.setVisibility(View.GONE);
        pad(subtitle,8,3,4);margins(subtitle,14,0,14,15);
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(v==stage&&r-l!=or-ol)fitSubtitle();
        });
        View gestures=layer(stage,new View(this),MATCH_PARENT,MATCH_PARENT,CENTER);
        gestures.setOnTouchListener(new Swipe());
        controls=layer(stage,new FrameLayout(this),MATCH_PARENT,MATCH_PARENT,CENTER);
        LinearLayout bar=layer(controls,row(),MATCH_PARENT,49,TOP);
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xac000000,0x00000000}));
        put(bar,glyph("back",FG,24,"뒤로",this::onBackPressed),42,46);
        put(bar,one(data.title,14,FG,true),0,42,1);
        cc=put(bar,glyph("sub",FG,23,"자막 켜기 또는 끄기",this::toggleSubs),43,46);
        put(bar,glyph("more",FG,21,"재생 설정",this::playerMenu),43,46);
        LinearLayout transport=layer(controls,row(),WRAP_CONTENT,62,CENTER);
        put(transport,glyph("prev10",FG,30,"10초 뒤로",()->seek(position-10000)),62,58);
        gap(transport,18);
        play=put(transport,glyph("play",Color.WHITE,29,"재생",this::playPause),58,58);
        tap(play,box(0xaa171822,30),30,this::playPause);gap(transport,18);
        put(transport,glyph("next10",FG,30,"10초 앞으로",()->seek(position+10000)),62,58);
        LinearLayout foot=layer(controls,row(),MATCH_PARENT,49,BOTTOM);
        foot.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xd3000000,0x00000000}));gap(foot,9);
        now=put(foot,one("00:00",12,FG,true),WRAP_CONTENT,40);
        timeline=put(foot,new SeekBar(this),0,45,1);timeline.setMax(10000);
        timeline.setProgressTintList(android.content.res.ColorStateList.valueOf(LIT));
        timeline.setThumbTintList(android.content.res.ColorStateList.valueOf(FG));
        timeline.setContentDescription("재생 위치");
        timeline.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){dragging=true;h.removeCallbacks(hide);}
            public void onProgressChanged(SeekBar b,int p,boolean user){if(user){now.setText(clock(duration*p/10000));info(clock(duration*p/10000));}}
            public void onStopTrackingTouch(SeekBar b){dragging=false;seek(duration*b.getProgress()/10000);scheduleHide();}
        });
        remaining=put(foot,one("00:00",12,FG,false),WRAP_CONTENT,40);gap(foot,3);
        rateBtn=put(foot,btn(rateLabel(speed),12,FG,0x00000000,12,this::speeds),58,42);
        expand=put(foot,glyph("full",FG,24,"전체화면",this::toggleFull),42,46);
        lock=layer(stage,glyph("lock",FG,21,"잠금 해제",this::unlock),48,48,START|CENTER_VERTICAL);
        tap(lock,box(0xb0212130,24),24,this::unlock);margins(lock,16,0,0,0);
        seekInfo=layer(stage,txt("",16,FG,true),WRAP_CONTENT,WRAP_CONTENT,CENTER);pad(seekInfo,17,11,11);
        seekInfo.setBackground(box(0xe01d2131,15));seekInfo.setVisibility(View.GONE);
        chip198=layer(stage,txt("",12,MINT,true),WRAP_CONTENT,WRAP_CONTENT,TOP|LEFT);
        chip198.setBackground(box(0xd0122329,12));pad(chip198,10,6,6);setupChip();
        chip198.setVisibility(View.GONE);chip198.setOnClickListener(v->status198());
        previewBadge=layer(stage,txt("미리보기 · 저장 안 함",12,MINT,true),WRAP_CONTENT,WRAP_CONTENT,TOP|START);
        margins(previewBadge,12,50,0,0);pad(previewBadge,9,4,4);previewBadge.setBackground(box(0xdc101622,8));previewBadge.setVisibility(View.GONE);
        lower=put(app,col(),MATCH_PARENT,0,1);pad(lower,15,12,2);
        liveLang=prefs.getInt("liveLang",3);liveTarget=prefs.getInt("liveTarget",1);liveModel=prefs.getInt("live192",prefs.getInt("liveModel",0)==3?0:prefs.getInt("liveModel",0));waitSync=prefs.getBoolean("sync",false);
        LinearLayout strip=put(lower,row(),MATCH_PARENT,54);strip.setBackground(box(CARD,15));pad(strip,12,0,0);
        liveLabel=put(strip,txt("",12,FG,true),0,48,1);liveLabel.setMaxLines(2);
        liveLabel.setOnClickListener(v->toggleLive());
        liveLanguage=put(strip,btn("",12,LIT,SURF,12,this::chooseLive),137,40);
        liveSwitch=put(strip,new android.widget.Switch(this),60,48);
        liveSwitch.setContentDescription("실시간 자막 인식");liveSwitch.setOnCheckedChangeListener((v,on)->{if(on!=(live!=null))toggleLive();});
        liveDetail=put(lower,txt("",12,MINT,false),MATCH_PARENT,WRAP_CONTENT);
        liveUI();gap(lower,8);
        LinearLayout tools=put(lower,row(),MATCH_PARENT,52);
        aiBtn=put(tools,primary("AI 자막 생성",this::generate),0,50,1);gap(tools,9);
        TextView fileBtn=put(tools,btn("자막 열기",14,FG,SURF,14,this::importSubs),93,50);
        gap(tools,8);Glyph cfg=put(tools,glyph("tune",LIT,23,"자막 설정",this::subOptions),50,50);
        tap(cfg,box(SURF,14),14,this::subOptions);
        progress=put(lower,new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),MATCH_PARENT,8);progress.setMax(100);progress.setVisibility(View.GONE);
        banner=put(lower,txt("",13,MINT,false),MATCH_PARENT,WRAP_CONTENT);banner.setMinHeight(d(30));banner.setVisibility(View.GONE);
        LinearLayout mid=put(lower,row(),MATCH_PARENT,56);
        gap(mid,2);subHeading=put(mid,one("자막",16,FG,true),0,42,1);
        sourceToggle=put(mid,btn("",13,MINT,0,10,this::changeDual),WRAP_CONTENT,43);paintSourceToggle();
        put(mid,glyph("folder",SUB,20,"영상 열기",this::chooseVideo),43,43);
        put(mid,btn("저장",14,LIT,0,10,this::export),55,43);
        View line=put(lower,new View(this),MATCH_PARENT,1);line.setBackgroundColor(EDGE);
        empty=put(lower,txt("",14,SUB,false),MATCH_PARENT,0,1);empty.setGravity(CENTER);empty.setLineSpacing(d(6),1);
        list=put(lower,new ListView(this),MATCH_PARENT,0,1);list.setDivider(null);list.setSelector(new ColorDrawable(0x25ff8971));list.setClipToPadding(false);pad(list,0,5,24);
        adapter=new Rows();list.setAdapter(adapter);
        list.setOnTouchListener((v,e)->{manualUntil=SystemClock.uptimeMillis()+5200;return false;});
        subHeading.setOnClickListener(v->{manualUntil=0;if(highlight>=0)list.setSelectionFromTop(highlight,d(36));});
        list.setOnItemClickListener((a,v,i,l)->{if(i<cues.size()){seek(cues.get(i).a+delay);if(player!=null&&!player.isPlaying())startPlayback();}});
        list.setOnItemLongClickListener((a,v,i,l)->{edit(i);return true;});
        fit(wide());positionUI();refreshRows();watchWork();
    }
    void info(String s){seekInfo.setText(s);seekInfo.setVisibility(View.VISIBLE);h.removeCallbacks(hideInfo);h.postDelayed(hideInfo,820);}
    final Runnable hideInfo=()->{if(seekInfo!=null)seekInfo.setVisibility(View.GONE);};
    void unlock(){locked=false;setChrome(true);info("잠금 해제");}
    class Swipe implements View.OnTouchListener{
        int mode,initialVolume,maximum;float x0,y0,bright;long anchor,to;
        final GestureDetector gestures=new GestureDetector(Main.this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){setChrome(mutedControls);return true;}
            @Override public boolean onDoubleTap(MotionEvent e){
                if(locked)return true;
                float x=e.getX()/Math.max(1,stage.getWidth());
                if(x>.36f&&x<.64f)playPause();
                else{long diff=x<=.36f?-10000:10000;seek(position+diff);info(diff<0?"−10초":"+10초");}
                return true;
            }
        });
        public boolean onTouch(View v,MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&live!=null&&!locked)pulseChip();
            gestures.onTouchEvent(e);if(locked)return true;
            float dx=e.getX()-x0,dy=y0-e.getY();
            switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                mode=0;x0=e.getX();y0=e.getY();anchor=position;to=position;
                bright=getWindow().getAttributes().screenBrightness;
                if(bright<0)bright=android.provider.Settings.System.getInt(getContentResolver(),android.provider.Settings.System.SCREEN_BRIGHTNESS,128)/255f;
                initialVolume=audio.getStreamVolume(AudioManager.STREAM_MUSIC);maximum=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                break;
            case MotionEvent.ACTION_MOVE:
                if(mode==0&&Math.max(Math.abs(dx),Math.abs(dy))>d(13))mode=Math.abs(dx)>Math.abs(dy)?1:x0<v.getWidth()/2f?2:3;
                if(mode==1){to=Math.max(0,Math.min(duration,anchor+(long)(dx/Math.max(1,v.getWidth())*Math.min(150000,duration))));info(clock(to));}
                if(mode==2){WindowManager.LayoutParams lp=getWindow().getAttributes();lp.screenBrightness=Math.max(.03f,Math.min(1f,bright+dy/v.getHeight()));getWindow().setAttributes(lp);info("밝기  "+Math.round(lp.screenBrightness*100)+"%");}
                if(mode==3){int vol=Math.max(0,Math.min(maximum,initialVolume+Math.round(dy*maximum/v.getHeight())));
                    try{audio.setStreamVolume(AudioManager.STREAM_MUSIC,vol,0);}catch(Exception ignored){}info("음량  "+Math.round(100f*vol/Math.max(1,maximum))+"%");}
                break;
            case MotionEvent.ACTION_UP:if(mode==1)seek(to);mode=0;break;
            }
            return true;
        }
    }
    final MediaPlayer.ScaleType[] scales={MediaPlayer.ScaleType.SURFACE_BEST_FIT,MediaPlayer.ScaleType.SURFACE_FIT_SCREEN,MediaPlayer.ScaleType.SURFACE_FILL,MediaPlayer.ScaleType.SURFACE_16_9,MediaPlayer.ScaleType.SURFACE_4_3,MediaPlayer.ScaleType.SURFACE_ORIGINAL};
    final String[] scaleNames={"원본 비율 맞춤","확대해 채우기","화면에 늘이기","16 : 9","4 : 3","원본 크기"};
    String rateLabel(int i){return String.valueOf(SPEEDS[i]).replace(".0","")+"×";}
    void speeds(){
        String[] names=new String[SPEEDS.length];for(int i=0;i<names.length;i++)names[i]=rateLabel(i);
        options("재생 속도",names,speed,i->{speed=i;player.setRate(SPEEDS[i]);rateBtn.setText(rateLabel(speed));info(rateLabel(speed));});
    }
    void playerMenu(){
        Sheet s=new Sheet("재생 설정");
        s.option("실시간 자막     "+(live==null?"꺼짐":"켜짐"),live!=null,this::toggleLive);
        s.option("실시간 설정     "+pair(),false,this::chooseLive);
        s.option("AI 자막 생성 및 관리",false,this::generate);
        s.option("일한 설정과 내 표현 사전",false,this::jaSettings);
        s.option("화면 비율     "+scaleNames[scale],false,()->options("화면 비율",scaleNames,scale,i->{scale=i;player.setVideoScale(scales[i]);}));
        s.option("오디오 트랙",false,()->trackMenu(false));
        s.option("영상에 포함된 자막",false,()->trackMenu(true));
        s.option("한 편 반복     "+(repeat?"켜짐":"꺼짐"),repeat,()->{repeat=!repeat;info(repeat?"반복 켜짐":"반복 꺼짐");});
        s.option("화면 터치 잠금",false,()->{locked=true;setChrome(true);info("왼쪽 자물쇠로 해제");});
        s.option("재생 방식     "+engines[engine],false,()->options("재생 방식",engines,prefs.getInt("engine",0),n->{
            prefs.edit().putInt("engine",n).apply();
            long keep=position;
            requestOpen(data.uri,data.title,0,false,keep,live==null?-1:liveLang);
        }));
        s.option("다른 영상 열기",false,this::chooseVideo);s.show();
    }
    void trackMenu(boolean sub){
        if(sub&&live!=null){toast("실시간 자막을 먼저 꺼 주세요.");return;}
        if(sub && player.platform){
            confirm("영상에 포함된 자막","내장 자막을 고르려면 이 영상을 VLC 호환 재생으로 다시 엽니다.","VLC로 열기",()->{
                long keep=position;requestOpen(data.uri,data.title,3,false,keep,-1);
            });return;
        }
        Playback.Track[] a=sub?player.getSpuTracks():player.getAudioTracks();
        if(a==null||a.length<1){toast(sub?"영상에 포함된 자막이 없습니다.":"오디오 트랙이 없습니다.");return;}
        Sheet s=new Sheet(sub?"내장 자막":"오디오 트랙");
        for(Playback.Track t:a){
            int id=t.id;s.option(id<0?"끄기":t.name==null?"트랙 "+id:t.name,(sub?player.getSpuTrack():player.getAudioTrack())==id,()->{
                if(sub){player.setSpuTrack(id);showSubs=false;updateSubtitle();}else {player.setAudioTrack(id);if(live!=null)restartLive();}
            });
        }
        s.show();
    }
    void toggleSubs(){
        if(live==null&&cues.isEmpty()){
            if(player.getSpuTrack()>=0){player.setSpuTrack(-1);info("내장 자막 끄기");}
            else if(player.getSpuTracksCount()>0)trackMenu(true);else generate();return;
        }
        showSubs=!showSubs;
        if(showSubs)player.setSpuTrack(-1);
        updateSubtitle();info(showSubs?"자막 켜기":"자막 끄기");
    }
    void fitSubtitle(){
        int sp=(full?new int[]{19,24,29,34}:new int[]{14,17,20,23})[sizeIndex];
        float px=android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,sp,getResources().getDisplayMetrics());
        String text=subtitle.getText().toString();
        int room=stage==null?0:stage.getWidth()-d(50);
        if(room>0&&!text.isEmpty()&&Speech.length(text)<=58){
            android.text.TextPaint paint=new android.text.TextPaint(subtitle.getPaint());
            paint.setTextSize(px);
            float widest=0;
            for(String line:text.split("\n"))widest=Math.max(widest,paint.measureText(line));
            if(widest>room)px*=room/widest;
        }
        subtitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px);
    }
    void styleSub(){
        fitSubtitle();
        subtitle.setBackground(box(prefs.getBoolean("dark",true)?0x9c000000:0,6));
    }
    void refreshRows(){
        if(data==null)return;
        previewBadge.setVisibility(previewing&&live==null?View.VISIBLE:View.GONE);
        boolean no=cues.isEmpty();highlight=-1;
        boolean paired=live!=null&&(liveLang==3||liveLang==0)&&liveTarget==1;
        if(!paired)for(Cue row:cues)if(!row.source.isEmpty()){paired=true;break;}
        sourceToggle.setVisibility(paired?View.VISIBLE:View.GONE);
        subHeading.setText(no?"자막 목록":"자막  "+cues.size());
        list.setVisibility(no?View.GONE:View.VISIBLE);empty.setVisibility(no?View.VISIBLE:View.GONE);
        empty.setText(live!=null&&live.done?"이 구간에서 말소리를 찾지 못했습니다.":busyHere()?"말소리를 찾고 있습니다.\n완성된 문장부터 여기에 표시됩니다.":"AI 자막을 만들거나 자막 파일을 열어 보세요.\n문장을 누르면 해당 장면으로 이동합니다.");
        adapter.notifyDataSetChanged();updateSubtitle();
    }
    void updateSubtitle(){
        if(data==null||subtitle==null)return;
        int i=active(cues,position-delay);
        int draft=i<0&&live!=null?active(live.drafts,position-delay):-1;
        String line=i>=0?cues.get(i).text:draft>=0?live.drafts.get(draft).text:"";
        boolean visible=showSubs&&!line.isEmpty()&&!atEnd;
        subtitle.setVisibility(visible?View.VISIBLE:View.GONE);
        if(visible && !line.contentEquals(subtitle.getText())){
            subtitle.setText(line);fitSubtitle();
        }
        cc.change("sub",((live!=null||!cues.isEmpty())&&showSubs)||(loaded&&player!=null&&player.getSpuTrack()>=0)?MINT:FG);
        if(highlight!=i){
            highlight=i;adapter.notifyDataSetChanged();
            if(i>=0&&!full&&(i<list.getFirstVisiblePosition()||i>list.getLastVisiblePosition()-1)&&SystemClock.uptimeMillis()>manualUntil)list.setSelectionFromTop(i,d(36));
        }
    }
    long manualUntil;
    class Rows extends BaseAdapter{
        public int getCount(){return cues.size();}
        public Cue getItem(int k){return cues.get(k);}
        public long getItemId(int k){return k;}
        public View getView(int k,View v,ViewGroup parent){
            LinearLayout r=(LinearLayout)v;
            if(r==null){
                r=row();r.setMinimumHeight(d(59));pad(r,3,6,6);
                put(r,one("",12,LIT,true),63,44);
                put(r,txt("",15,FG,false),0,WRAP_CONTENT,1);
                put(r,glyph("pen",DIM,17,"자막 수정",()->{}),40,44);
                r.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            }
            Cue c=cues.get(k);boolean active=k==highlight;
            r.setBackground(box(active?0xff283240:0x00000000,13));
            TextView time=(TextView)r.getChildAt(0);time.setGravity(CENTER);time.setText(clock(c.a+delay));time.setTextColor(active?MINT:LIT);
            TextView body=(TextView)r.getChildAt(1);if(dual&&!c.source.isEmpty()){
                SpannableString both=new SpannableString(c.text+"\n"+c.source);
                int at=c.text.length()+1;
                both.setSpan(new android.text.style.ForegroundColorSpan(active?MINT:SUB),at,both.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                both.setSpan(new android.text.style.RelativeSizeSpan(.87f),at,both.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                body.setText(both);
            }else body.setText(c.text);
            body.setTextColor(active?FG:0xffc3cada);
            r.getChildAt(2).setOnClickListener(b->edit(k));return r;
        }
    }
    boolean busyHere(){if(live!=null)return true;Work w=CaptionService.current;return w!=null&&!w.done&&data!=null&&w.uri.equals(data.uri);}
    boolean previewing;
    void edit(int k){
        if((busyHere()||previewing)&&k>=0&&k<cues.size()&&!cues.get(k).source.isEmpty()){
            Cue entry=cues.get(k);
            Sheet compare=new Sheet("일본어 원문 확인");
            compare.desc(entry.source);
            put(compare.body,txt(entry.text,17,FG,true),MATCH_PARENT,WRAP_CONTENT);gap(compare.body,16);
            compare.desc("진행 중인 자막은 유지합니다. 원문 한 문장에 맞는 한국어 표현을 사전에 저장하면 다음 번역부터 사용합니다.");
            compare.option("내 표현 사전으로 복사",false,()->lexicon(entry));
            compare.show();return;
        }
        if(previewing){toast("미리보기 중입니다. 자막 설정에서 기존 자막으로 돌아가세요.");return;}
        if(busyHere()){toast("생성을 끝내거나 중지한 뒤 수정해 주세요.");return;}
        if(k<0||k>=cues.size())return;
        Cue c=cues.get(k);
        Sheet s=new Sheet("자막 수정");s.desc(stamp(c.a,true)+"   –   "+stamp(c.b,true));
        if(!c.source.isEmpty())s.desc(c.source);
        EditText field=put(s.body,new EditText(this),MATCH_PARENT,WRAP_CONTENT);field.setTextColor(FG);field.setTextSize(17);
        field.setMinLines(2);field.setMaxLines(6);field.setText(c.text);field.setSelection(c.text.length());gap(s.body,15);
        if(!c.source.isEmpty())s.option("내 표현 사전으로 복사",false,()->{
            lexicon(new Cue(c.a,c.b,field.getText().toString(),c.source));
            toast("원문 전체와 번역을 확인한 뒤 사전에 저장하세요.");
        });
        LinearLayout bar=put(s.body,row(),MATCH_PARENT,48);
        put(bar,btn("삭제",15,0xffffa5a5,SURF,13,()->{
            s.dia.dismiss();confirm("이 자막을 삭제할까요?",c.text,"문장 삭제",()->{ArrayList<Cue> next=new ArrayList<>(cues);next.remove(k);replaceWith(next,"문장을 삭제했습니다.");});
        }),82,48);gap(bar,10);
        put(bar,primary("수정 저장",()->{
            String t=field.getText().toString().trim();if(t.isEmpty()){toast("자막 내용을 입력하세요.");return;}
            ArrayList<Cue> next=new ArrayList<>(cues);next.set(k,new Cue(c.a,c.b,t,c.source));s.dia.dismiss();replaceWith(next,"자막을 수정했습니다.");
        }),0,48,1);s.show();
    }
    void replaceWith(ArrayList<Cue> next,String text){
        if(data==null||busyHere())return;
        try{
            Speech.paginate(next);
            File f=CaptionService.file(this,data.uri);if(next.isEmpty()){if(!Subs.remove(f))throw new IOException();}else save(f,next);
            Subs.remove(CaptionService.partial(this,data.uri));CaptionService.checkpoints(this,data.uri).edit().clear().apply();
            previewing=false;cues=next;showSubs=true;player.setSpuTrack(-1);refreshRows();toast(text);
        }catch(Exception e){toast("기기 저장 공간을 확인해 주세요.");}
    }
    void importSubs(){
        if(busyHere()){toast("AI 자막 생성을 먼저 중지해 주세요.");return;}
        if(cues.isEmpty())pick(SUBTITLE);else confirm("다른 자막 열기","새 자막이 현재 자막을 대체합니다. 기존 자막은 저장 버튼으로 내보낼 수 있습니다.","파일 선택",()->pick(SUBTITLE));
    }
    void export(){
        if(cues.isEmpty()){toast("저장할 자막이 없습니다.");return;}
        options("자막 파일 저장",new String[]{"SRT  ·  일반 동영상 자막","VTT  ·  웹 동영상 자막"},-1,i->{
            String base=safeName(data.title);
            try{
                File tmp=File.createTempFile("sub-export-", ".tmp",getCacheDir());
                java.nio.file.Files.write(tmp.toPath(),format(cues,i==1,delay).getBytes(StandardCharsets.UTF_8));
                exportName=tmp.getName();
            }catch(IOException ex){toast("내보내기 임시 저장 공간을 확인해 주세요.");return;}
            Intent out=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(i==1?"text/vtt":"application/x-subrip").putExtra(Intent.EXTRA_TITLE,base+(i==1?".vtt":".srt"));
            try{startActivityForResult(out,EXPORT);}catch(Exception e){toast("파일 저장 앱을 찾을 수 없습니다.");}
        });
    }
    String delayLabel(){return String.format(Locale.US,"%+.1f초",delay/1000f);}
    void setDelay(long t,TextView display){
        delay=Math.max(-600000,Math.min(600000,t));if(live==null)prefs.edit().putLong(data.key+"-delay",delay).apply();display.setText(delayLabel());updateSubtitle();
    }
    void subOptions(){
        Sheet s=new Sheet("자막 설정");
        if(data!=null)s.option("이 영상 자막 저장",false,()->{
            VideoData video=data;int track=live!=null?live.track:prefs.getInt(video.key+".track",0);
            String saved=live!=null?live.lang:prefs.getString(video.key+".lang","ja");
            confirm("자막 저장","현재 트랙의 캐시 자막으로 앱에 저장한 자막을 교체합니다.","저장",()->io.execute(()->{
                try{SegmentCache.get(this,video.uri,track,saved).exportSrt(CaptionService.file(this,video.uri));h.post(()->toast("SRT와 원문 저장 완료"));}
                catch(Exception e){h.post(()->toast("저장할 자막과 여유 공간을 확인하세요."));}
            }));
        });
        s.desc("AI 및 외부 자막 싱크  ·  양수면 늦게 표시됩니다. 저장할 때도 적용됩니다.");
        LinearLayout tuning=put(s.body,row(),MATCH_PARENT,48);
        TextView val=one(delayLabel(),18,MINT,true);val.setGravity(CENTER);
        put(tuning,btn("− 0.5초",14,FG,SURF,12,()->setDelay(delay-500,val)),0,46,1);
        put(tuning,val,100,46);
        put(tuning,btn("+ 0.5초",14,FG,SURF,12,()->setDelay(delay+500,val)),0,46,1);
        put(s.body,btn("싱크 초기화",13,SUB,0,12,()->setDelay(0,val)),MATCH_PARENT,44);
        String[] sizes={"작게","보통","크게","아주 크게"};
        s.option("글자 크기    "+sizes[sizeIndex],false,()->options("자막 글자 크기",sizes,sizeIndex,i->{sizeIndex=i;prefs.edit().putInt("size",i).apply();styleSub();}));
        boolean bg=prefs.getBoolean("dark",true);
        s.option("검은색 자막 배경    "+(bg?"켜짐":"꺼짐"),bg,()->{prefs.edit().putBoolean("dark",!bg).apply();styleSub();});
        s.option("내장 자막 선택",false,()->trackMenu(true));
        if(previewing&&!busyHere())s.option("미리보기 종료 · 기존 자막 복원",true,()->{
            File f=CaptionService.file(this,data.uri);
            cues=Subs.load(f.isFile()?f:CaptionService.partial(this,data.uri));Speech.paginate(cues);
            previewing=false;refreshRows();
        });
        if(!busyHere() && CaptionService.partial(this,data.uri).isFile())s.option("중지한 자막 임시본 열기",false,()->{
            ArrayList<Cue> draft=Subs.load(CaptionService.partial(this,data.uri));
            if(draft.isEmpty()){toast("임시 자막이 비어 있습니다.");return;}previewing=false;cues=draft;Speech.paginate(cues);showSubs=true;player.setSpuTrack(-1);refreshRows();
        });
        if(!busyHere()&&!cues.isEmpty())s.option("저장된 자막 삭제",false,()->confirm("자막 삭제","이 영상에 연결된 앱 내 자막과 임시본이 삭제됩니다. 내보낸 파일은 유지됩니다.","삭제",()->replaceWith(new ArrayList<>(),"자막을 삭제했습니다.")));
        s.show();
    }
    void selectLang(int v){lang=v;prefs.edit().putInt("lang",lang).apply();}
    int batchModel(){
        int saved=prefs.getInt("jpModel19",-1);
        return saved>=0&&saved<=4?saved:jpModel();
    }
    void generate(){generate(false);}
    void generate(boolean japan){
        if(live!=null){confirm("전체 자막 생성","실시간 임시 자막을 닫고 백그라운드 생성 설정을 엽니다. 필요한 자막은 먼저 저장하세요.","설정 열기",()->{if(live!=null)toggleLive();generate(japan);});return;}
        if(data==null)return;
        Work w=CaptionService.current;
        if(w!=null&&!w.done){
            if(!w.uri.equals(data.uri)){
                confirm("다른 영상의 자막을 만들고 있습니다.","한 번에 한 영상씩 처리할 수 있습니다.","진행 중인 영상 보기",()->select(w.uri));return;
            }
            Sheet sh=new Sheet("AI 자막 생성 중");
            sh.desc(w.display()+"   ·   "+w.remaining()+"   ·   "+w.count+"개 완성\n\n"+clock(w.now)+" / "+clock(w.total)+"\n완성된 문장은 바로 재생하고 저장할 수 있습니다. 중지하면 임시본으로 보관됩니다.");
            sh.option("계속 생성하기",true,()->{});
            sh.option("생성 중지",false,()->{if(!w.done){w.cancel();toast("현재 작업을 중지하고 있습니다.");}});sh.show();return;
        }

        if(japan&&batchModel()!=4&&askSmall(()->generate(true)))return;
        final long t=atEnd?0:position;
        final int[] mode={0},quality={japan?prefs.getInt("jpRetry18",0):prefs.getInt("retry13",0)},track={0};
        Sheet sh=new Sheet(japan?"일본어 → 한국어 자막":"AI 자막 생성");
        sh.desc("영상 전체 자막을 만들어 저장·내보내기");

        final VideoData forVideo=data;
        Intent resume=CaptionService.resumeJob(this,data.uri,data.title);
        if(resume!=null){
            sh.option(clock(resume.getLongExtra("from",0))+"부터 이어 만들기",false,()->requestJob(resume));
            if(resume.getIntExtra("model",0)==1||resume.getBooleanExtra("careful",false)){
                sh.option("Base · 일반 속도로 이어 만들기",false,()->requestJob(resume.putExtra("model",0).putExtra("careful",false)));
            }
            sh.desc("이어 만들기는 중단 당시의 언어를 유지합니다. 아래에서 새로 시작하면 임시본을 교체합니다.");
        }
        int[] src={japan?3:lang},dst={japan?1:prefs.getInt("target",1)},model={japan?batchModel():prefs.getInt("model",0)};
        cards(sh,false,src,dst,model);
        File oldDraft=CaptionService.partial(this,data.uri);
        boolean oldPreview=CaptionService.checkpoints(this,data.uri).getLong("end",0)>0;
        if(oldPreview&&oldDraft.isFile())sh.desc("이전 버전의 미리보기 임시본은 전체 자막으로 이어 만들 수 없습니다. 전체 생성을 새로 시작하세요.");
        boolean legacy=!oldPreview&&resume==null&&oldDraft.isFile()&&oldDraft.length()>0;
        CheckBox recovery=new CheckBox(this);
        if(legacy){
            recovery.setText("이전 임시본 마지막 자막부터 이어 만들기");
            recovery.setTextColor(MINT);
            put(sh.body,recovery,MATCH_PARENT,WRAP_CONTENT);
            sh.desc("이전 버전 임시본은 아래 언어와 트랙을 직접 맞춰 주세요. 선택하면 분석 구간 대신 마지막 자막 이후부터 끝까지 처리합니다.");
        }
        sh.desc("영상을 닫거나 화면을 꺼도 계속 생성합니다. 알림에서 남은 시간을 확인할 수 있습니다.");
        if(japan){
            put(sh.body,one("음성 인식",14,SUB,true),MATCH_PARENT,32);
            TextView asr=put(sh.body,btn("",15,MINT,SURF,12,()->{}),MATCH_PARENT,49);
            String[] names={"기본 · Base","고정확도 · Small","속도 우선 · Tiny","일본어 특화 · Kotoba","일본어 초고속 · SenseVoice"};
            watchSheet(sh,()->asr.setText(names[model[0]]+"  ▾"));
            asr.setOnClickListener(v->options("음성 인식 모델",names,model[0],i->{model[0]=i;asr.setText(names[i]+"  ▾");}));
            sh.desc("SenseVoice 약 240MB · Kotoba 약 538MB · Small 약 190MB · Tiny 약 32MB. 처음에만 확인 후 받습니다.");
        }else languageControls(sh,src,dst,model);
        ArrayList<String> tracks=new ArrayList<>();
        Playback.Track[] sources=loaded?player.getAudioTracks():null;
        if(sources!=null)for(Playback.Track a:sources)if(a.id>=0){
            if(player.getAudioTrack()==a.id)track[0]=tracks.size();tracks.add(a.name==null?"오디오 "+(tracks.size()+1):a.name);
        }
        if(tracks.size()>1){
            TextView tr=btn("소리     "+tracks.get(track[0]),14,FG,SURF,12,()->{});tr.setGravity(CENTER_VERTICAL);pad(tr,14,0,0);
            tr.setOnClickListener(v->options("분석할 오디오 트랙",tracks.toArray(new String[0]),track[0],i->{track[0]=i;tr.setText("소리     "+tracks.get(i));}));
            put(sh.body,tr,MATCH_PARENT,49);gap(sh.body,9);
        }
        put(sh.body,one("분석 구간",14,SUB,true),MATCH_PARENT,33);
        String[] ranges={"영상 전체","현재부터","1분 테스트 (저장 안 함)"};
        LinearLayout rangesBar=put(sh.body,row(),MATCH_PARENT,45);
        TextView explanation=txt("처음부터 끝까지 분석합니다.",13,DIM,false);
        String[] notes={"처음부터 끝까지 분석합니다.",clock(t)+"부터 끝까지 분석합니다.","지금 재생 위치부터 1분만 먼저 만들어 품질을 확인합니다."};
        choices(rangesBar,ranges,mode,()->explanation.setText(notes[mode[0]]));pad(explanation,0,8,10);put(sh.body,explanation,MATCH_PARENT,WRAP_CONTENT);
        put(sh.body,one("인식 방식",14,SUB,true),MATCH_PARENT,32);
        LinearLayout qualityBar=put(sh.body,row(),MATCH_PARENT,44);
        choices(qualityBar,new String[]{"일반 속도 (권장)","정밀 인식 (2~3배 느림)"},quality,()->{});
        gap(sh.body,7);
        TextView qualityNote=put(sh.body,txt("",13,SUB,false),MATCH_PARENT,WRAP_CONTENT);
        if(!cues.isEmpty()){
            TextView warn=put(sh.body,txt("1분 테스트 (저장 안 함)는 저장된 자막과 싱크를 유지합니다. 다른 구간은 완료 시 기존 자막을 교체합니다.",13,0xffffc693,false),MATCH_PARENT,WRAP_CONTENT);pad(warn,0,0,12);
        }
        TextView estimate=put(sh.body,txt("",14,MINT,true),MATCH_PARENT,WRAP_CONTENT);
        pad(estimate,3,9,12);
        watchSheet(sh,()->{
            boolean sense=model[0]==4;
            qualityBar.setVisibility(sense?View.GONE:View.VISIBLE);
            String note=sense?"SenseVoice는 일반 속도로 인식합니다.":"일반 속도 · 빠르고 무난하게 인식합니다.\n정밀 인식 · 소리가 작거나 겹칠 때만 쓰세요.";
            if(!note.contentEquals(qualityNote.getText()))qualityNote.setText(note);
            boolean pair=(src[0]==0||src[0]==3)&&dst[0]==1;
            boolean net=Lang.scene(CODES[src[0]],CODES[dst[0]])&&OnlineKey.enabled(prefs,false);
            boolean llm=pair&&!net&&"llm".equals(prefs.getString("engine18","onnx"))&&LlamaPack.ready(LlamaPack.directory(getNoBackupFilesDir()));
            String engine=net?providerLabel(false):llm?"Hy-MT2":pair&&prefs.getBoolean("direct15",true)?"ONNX":dst[0]==0||dst[0]==src[0]?"원문":"ML Kit";
            String grade=llm||model[0]==3?"매우 느림":sense?"빠름":quality[0]==1?"느림":model[0]==2?"빠름":"보통";
            String line="예상 속도  "+grade+" · "+new String[]{"Base","Small","Tiny","Kotoba","SenseVoice"}[model[0]]+" + "+engine;
            if(!line.contentEquals(estimate.getText()))estimate.setText(line);
        });
        TextView forecast=txt("",13,SUB,false);
        int[] lastRange={-1,-1,-1};
        watchSheet(sh,()->{
            if(lastRange[0]==track[0]&&lastRange[1]==mode[0]&&lastRange[2]==src[0])return;
            lastRange[0]=track[0];lastRange[1]=mode[0];lastRange[2]=src[0];String code=CODES[src[0]];
            long a=mode[0]==0?0:t,b=mode[0]==2?Math.min(duration,t+60000):duration;
            int audioTrack=track[0];
            io.execute(()->{
                long missing=0;
                for(long[] gap:SegmentCache.get(this,forVideo.uri,audioTrack,code).coverage(a,b))missing+=gap[1]-gap[0];
                long pct=b>a?100-missing*100/(b-a):0;
                String txt="재사용 가능 "+pct+"% · 미처리 구간 추정 "+(long)Math.ceil(missing/30000.)+"회(Gemini) 또는 "+missing/300+"자(DeepL)\n하루 남은 요청 수는 AI Studio에서 확인하세요.";
                h.post(()->forecast.setText(txt));
            });
        });
        put(sh.body,forecast,MATCH_PARENT,WRAP_CONTENT);
        put(sh.body,primary("자막 생성 시작",()->{
            sh.dia.dismiss();
            if(data!=forVideo){toast("선택한 영상이 바뀌었습니다. 자막 생성을 다시 열어 주세요.");return;}
            Work active=CaptionService.current;if(active!=null&&!active.done)return;
            long start=mode[0]==0?0:t,end=mode[0]==2?t+60000:0;
            if(japan)prefs.edit().putInt("jpModel19",model[0]).putInt("jpRetry18",quality[0]).apply();
            if(!japan){
                selectLang(src[0]);
                prefs.edit().putInt("target",dst[0]).putInt("model",model[0]).putInt("retry13",quality[0]).apply();
            }
            Intent job=new Intent(this,CaptionService.class).setData(data.uri).putExtra("lang",CODES[src[0]]).putExtra("target",CODES[dst[0]]).putExtra("model",model[0]).putExtra("title",data.title).putExtra("track",track[0])
                .putExtra("from",start).putExtra("end",end).putExtra("duration",duration).putExtra("careful",model[0]!=4&&quality[0]==1);
            if(recovery.isChecked()){
                Uri u=data.uri;
                io.execute(()->{
                    ArrayList<Cue> old=Subs.load(oldDraft);
                    h.post(()->{
                        if(data==null||!u.equals(data.uri))return;
                        if(old.isEmpty()){toast("임시본을 읽을 수 없습니다.");return;}
                        long from=old.get(old.size()-1).b;
                        if(duration>0&&from>=duration-200){toast("임시본이 끝까지 생성되어 있습니다. 자막 설정에서 열어 주세요.");return;}
                        requestJob(job.putExtra("resume",true).putExtra("from",from).putExtra("end",0L));
                    });
                });
            }else foreignConsent(false,CODES[src[0]],CODES[dst[0]],()->requestJob(job));
        }),MATCH_PARENT,52);
        sh.show();
    }
    boolean installed(int index){
        return index==4?SenseVoice.ready(SenseVoice.dir(getNoBackupFilesDir())):index==0||SmallModel.at(index).ready(this);
    }
    String downloadWarning(String size){
        return (PackJob.metered(this)?"현재 모바일 데이터 또는 종량제 연결을 사용 중입니다. ":"")+size+"를 받습니다. 데이터 요금이 발생할 수 있습니다. 계속 받을까요?";
    }
    String modelSize(int i){
        return new String[]{"Base","Small 약 190MB","Tiny 약 32MB","Kotoba 약 538MB","SenseVoice 약 240MB"}[i];
    }
    void requestJob(Intent job){
        int i=job.getIntExtra("model",0);
        if(installed(i)){authorizedJob(job);return;}
        boolean metered=PackJob.metered(this);
        AlertDialog.Builder ask=new AlertDialog.Builder(this).setTitle("음성 인식 모델 설치")
            .setMessage(downloadWarning(modelSize(i)))
            .setNegativeButton("취소",null)
            .setNeutralButton("Base로", (d,n)->authorizedJob(job.putExtra("model",0)));
        ask.setPositiveButton(metered?"계속 받기":"받기",(d,n)->authorizedJob(job));
        ask.show();
    }
    void authorizedJob(Intent job){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0){
            permissionJob=job;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},83);
        }else startJob(job);
    }
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] grants){
        super.onRequestPermissionsResult(code,perms,grants);
        if(code==84){
            if(grants.length==0||grants[0]!=0)toast("알림 없이 앱에서 진행 상황을 확인하세요.");
            if(prefs.getBoolean("direct15",true))PackJob.schedule(this,true,packMobile);
            return;
        }
        if(code!=83||permissionJob==null)return;
        Intent job=permissionJob;permissionJob=null;
        if(grants.length==0||grants[0]!=0)toast("알림이 꺼져 있어 앱에서 진행 상태를 확인하세요.");
        startJob(job);
    }
    void startJob(Intent job){
        try{
            startForegroundService(job);
            if(data!=null&&data.uri.equals(job.getData())){
                awaiting=true;aiBtn.setText("AI 준비 중");showSubs=true;if(loaded)player.setSpuTrack(-1);
            }
        }catch(Exception ex){toast("자막을 시작하지 못했습니다. 앱 화면에서 다시 시도해 주세요.");}
    }
    void choices(LinearLayout strip,String[] values,int[] index,Runnable changed){
        for(int i=0;i<values.length;i++){
            final int n=i;
            TextView b=btn(values[i],13,FG,SURF,11,()->{index[0]=n;paintChoices(strip,n);changed.run();});
            b.setPadding(d(2),0,d(2),0);
            if(Build.VERSION.SDK_INT>=26)b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            put(strip,b,0,MATCH_PARENT,1);if(i>0)margins(b,6,0,0,0);
        }
        paintChoices(strip,index[0]);
    }
    void paintChoices(LinearLayout p,int n){
        for(int i=0;i<p.getChildCount();i++){
            TextView b=(TextView)p.getChildAt(i);b.setTextColor(i==n?FG:SUB);b.setBackground(box(i==n?0xff954435:SURF,11));b.setSelected(i==n);
        }
    }
    void watchWork(){
        if(live!=null)return;
        Work w=CaptionService.current;
        if(data==null){
            if(homePack!=null){String summary=modelSummary();if(!summary.contentEquals(homePack.getText()))homePack.setText(summary);}
            if(homeJob!=null){boolean active=w!=null&&!w.done;homeJob.setVisibility(active?View.VISIBLE:View.GONE);
                if(active)homeJob.setText("AI 자막 생성 중   "+w.percent()+"%  ·  "+w.remaining());}
            return;
        }
        if(w==null||!w.uri.equals(data.uri))return;
        if(observed!=w){
            observed=w;seenCount=-1;doneSeen=w.done&&!awaiting;awaiting=false;
            if(doneSeen)return;
        }
        if(doneSeen)return;
        boolean done=w.done;
        progress.setVisibility(done?View.GONE:View.VISIBLE);progress.setIndeterminate(w.total<=w.from||w.now<=w.from);progress.setProgress(w.percent());
        banner.setVisibility(done?View.GONE:View.VISIBLE);banner.setText(w.display()+"  ·  "+w.remaining());
        aiBtn.setText(done?"AI 자막 생성":w.stop?"중지 중":w.now<=w.from?"생성 중  ·  중지":"생성 중  "+w.percent()+"%");
        if(!done&&seenCount!=w.count){
            seenCount=w.count;previewing=w.preview();cues=w.copy();refreshRows();
        }
        if(done){
            doneSeen=true;
            previewing=w.preview()&&w.count>0;
            if(w.saved || w.count>0){cues=w.copy();if(w.saved){delay=0;prefs.edit().remove(data.key+"-delay").apply();}}
            else {cues=Subs.load(CaptionService.file(this,data.uri));Speech.paginate(cues);}
            aiBtn.setText("AI 자막 생성");refreshRows();toast(w.message);
        }
    }
    Live live;
    TextView liveLabel,liveLanguage;
    android.widget.Switch liveSwitch;
    int liveLang,priorTrack,liveTarget;

    static final String[] OUTPUT=LANG.clone();
    static {OUTPUT[0]="원어 그대로";}
    String pair(){return LANG[liveLang]+(liveTarget==0?"":"→"+OUTPUT[liveTarget]);}
    long priorDelay;
    boolean priorShow,waiting;
    ArrayList<Cue> priorLines;
    void liveUI(){
        liveSwitch.setChecked(live!=null);
        liveLanguage.setText(pair()+" ▾");
        String label="실시간 자막",detail="";
        if(live!=null){
            label=live.failed?"중단 · 자막 유지":live.done?"실시간 · 완료":live.phase;
            if(live.done){
                if(liveTarget!=0)detail=CaptionStatus.counts(live.failed,live.directCount,live.backupCount,live.originalCount)+(live.phraseCount>0?" · 사전 "+live.phraseCount:"");
            }else{
                if(!live.usage.isEmpty())label+=" · "+live.usage;
                if(live.japanese&&liveTarget==1&&!PackJob.state.isEmpty())detail="일한 모델 "+PackJob.state;
                else if(live.japanese&&liveTarget==1){
                    long lead=(live.until-position)/1000;
                    detail=(liveModel==1?"Small":liveModel==2?"Tiny":liveModel==3?"SenseVoice":"Base(정확도 낮음)")+"  ·  "+(lead>0?lead+"초 앞까지 준비됨":lead<-1?(-lead)+"초 지연":waiting?"자막 기다리는 중":"실시간 번역");
                }
            }
        }
        if(live!=null){
            if(live.done&&live.onlineCount>0)detail="온라인 "+live.onlineCount+" · "+detail;
            if(live.audioMode)detail="Gemini 음성 · "+live.onlineCount+"구간 · "+Math.max(0,(live.until-position)/1000)+"초 앞";
            if(!live.warning.isEmpty())detail=live.warning.trim().replaceFirst("^· ","");
        }
        if(chip198!=null){
            String problem=live==null?"":live.failed?"인식 중단":live.error199;
            long now199=SystemClock.uptimeMillis();
            long old=indicator.errorUntil;indicator.observe(now199,problem);
            if(old!=indicator.errorUntil){h.removeCallbacks(hideChip);h.postDelayed(hideChip,3001);}
            drawChip();
            if(live!=null){
                String mode=prefs.getString("liveMode198","offline");
                String label198=waiting?"한국어 자막 준비 중":live.warning.contains("오늘 한도")?live.warning:live.warning.contains("DeepL 대신")?"DeepL 대신 번역 중":
                    live.warning.contains("DeepL")&&mode.equals("voice")?"기기 인식 + DeepL":mode.equals("offline")||!OnlineKey.enabled(prefs,true)?"기기 번역":
                    Math.max(0,(live.until-position)/1000)+"초 미리 준비 · "+(OnlineKey.primary(prefs,true)==1?"DeepL":OnlineKey.primary(prefs,true)>1?OnlineTranslator.NAMES[OnlineKey.primary(prefs,true)]:"AI");
                chip198.setText("● "+(problem.isEmpty()?label198:problem));
            }
        }
        if("1".equals(prefs.getString("deepAlert198",""))){prefs.edit().putString("deepAlert198","2").apply();toast("DeepL 남은 글자 수가 5만 자 미만입니다.");}
        liveDetail.setText(detail);liveDetail.setVisibility(detail.isEmpty()?View.GONE:View.VISIBLE);
        liveLabel.setText(label);
        liveLabel.setTextColor(live==null?FG:MINT);
    }
    TextView chip198;
    final Indicator indicator=new Indicator();
    boolean movingChip;
    final Runnable hideChip=()->{if(chip198!=null&&live!=null)drawChip();};
    void drawChip(){
        int mode=prefs.getInt("status199",0),alpha=prefs.getInt("opacity199",92);
        boolean show=live!=null&&alpha>0&&(movingChip||indicator.show(mode,SystemClock.uptimeMillis()));
        chip198.setAlpha(alpha/100f);chip198.setVisibility(show?View.VISIBLE:View.GONE);
    }
    void pulseChip(){
        indicator.touch(SystemClock.uptimeMillis());drawChip();
        h.removeCallbacks(hideChip);h.postDelayed(hideChip,3001);
    }
    void placeChip(){
        if(chip198==null||stage==null||movingChip)return;
        int corner=prefs.getInt("corner199",2);
        float x=prefs.getFloat("chipX199",corner%2),y=prefs.getFloat("chipY199",corner<2?0:1);
        int w=stage.getWidth()-chip198.getWidth(),height=stage.getHeight()-chip198.getHeight();
        int top=Math.min(d(58),Math.max(0,height/4)),bottom=Math.min(d(88),Math.max(0,height/3));
        chip198.setX(Math.max(0,d(10)+x*Math.max(0,w-d(20))));
        chip198.setY(prefs.contains("chipY199")?y*Math.max(0,height):top+y*Math.max(0,height-top-bottom));
    }
    void setupChip(){
        chip198.setSingleLine();chip198.setEllipsize(TextUtils.TruncateAt.END);
        chip198.setMaxWidth(d(290));
        chip198.addOnLayoutChangeListener((v,a,b,c,e,f,g,i,j)->placeChip());
        stage.addOnLayoutChangeListener((v,a,b,c,e,f,g,i,j)->{
            if(v==stage){chip198.setMaxWidth(Math.max(1,Math.min(d(290),c-a-d(20))));placeChip();}
        });
        chip198.setOnTouchListener(new View.OnTouchListener(){
            float sx,sy,x,y;
            public boolean onTouch(View v,MotionEvent e){
                float dx=e.getRawX()-sx,dy=e.getRawY()-sy;
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        sx=e.getRawX();sy=e.getRawY();x=v.getX();y=v.getY();movingChip=true;drag=false;break;
                    case MotionEvent.ACTION_MOVE:
                        if(!drag&&Math.hypot(dx,dy)<ViewConfiguration.get(Main.this).getScaledTouchSlop())break;
                        drag=true;v.setX(Math.max(d(10),Math.min(stage.getWidth()-v.getWidth()-d(10),x+dx)));
                        v.setY(Math.max(0,Math.min(stage.getHeight()-v.getHeight(),y+dy)));break;
                    case MotionEvent.ACTION_UP:
                        movingChip=false;
                        if(drag)prefs.edit().putFloat("chipX199",(v.getX()-d(10))/Math.max(1,stage.getWidth()-v.getWidth()-d(20)))
                            .putFloat("chipY199",v.getY()/Math.max(1,stage.getHeight()-v.getHeight())).apply();
                        else v.performClick();
                        pulseChip();break;
                    case MotionEvent.ACTION_CANCEL:movingChip=false;placeChip();drawChip();break;
                }
                return true;
            }
            boolean drag;
        });
    }
    void chipSettings(){
        Sheet s=new Sheet("화면 안내 표시");
        s.desc("자동은 영상을 터치하거나 새 오류가 생길 때 3초간 표시합니다. 자막은 그대로 보입니다.");
        int[] mode={prefs.getInt("status199",0)},corner={prefs.contains("chipX199")?-1:prefs.getInt("corner199",2)};
        choices(put(s.body,row(),MATCH_PARENT,46),new String[]{"자동","항상 표시","오류만","숨김"},mode,()->{
            prefs.edit().putInt("status199",mode[0]).apply();if(chip198!=null)pulseChip();
        });
        s.desc("위치 · 재생 화면에서 안내를 직접 끌어 옮길 수도 있습니다.");
        choices(put(s.body,row(),MATCH_PARENT,46),new String[]{"왼쪽 위","오른쪽 위","왼쪽 아래","오른쪽 아래"},corner,()->{
            prefs.edit().putInt("corner199",corner[0]).remove("chipX199").remove("chipY199").apply();placeChip();
        });
        SeekBar bar=new SeekBar(this);bar.setMax(100);bar.setProgress(prefs.getInt("opacity199",92));
        TextView label=put(s.body,txt("불투명도 "+bar.getProgress()+"%",14,FG,false),MATCH_PARENT,40);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int v,boolean user){
                if(user){label.setText("불투명도 "+v+"%");prefs.edit().putInt("opacity199",v).apply();if(chip198!=null)pulseChip();}
            }
        });
        put(s.body,bar,MATCH_PARENT,46);s.show();
    }

    void selectService(boolean realtime,int n){
        android.content.SharedPreferences.Editor e=prefs.edit().putInt(realtime?"liveService198":"batchService198",n)
            .putBoolean(realtime?"textLive198":"job198",true).putBoolean(realtime?"dualText198":"dualJob198",false);
        if(realtime)e.putBoolean("voice198",false).putString("liveMode198",n==1?"fast":n==3?"auto":n==5?"groq":"other");
        else e.putString("batchMode198",n==1?"fast":n==3?"balanced":"other");
        e.apply();
    }
    String usage198(){
        String today="오늘 Gemini 요청 "+prefs.getString("gemTotal."+Limits.day(),"0")+"회";
        if(OnlineKey.has(prefs,5))today+="  |  Groq "+OnlineTranslator.today(prefs.getString("chatDay.5",""))+"회 (무료 하루 100회)";
        if(!OnlineKey.has(prefs,1))return today;
        OnlineTranslator.Store view=new OnlineTranslator.Store(){
            public String get(String k){return prefs.getString(k,"");}
            public void put(String k,String v){}
        };
        long limit=Limits.number(view,"deepUsageLimit"),keyLimit=Limits.number(view,"deepUsageKeyLimit");
        long left=prefs.contains("deepUsageLimit")?Math.max(0,limit-Limits.number(view,"deepUsageCount")):-1;
        if(keyLimit>0)left=Math.min(left,Math.max(0,keyLimit-Limits.number(view,"deepUsageKeyCount")));
        return today+"  |  "+Limits.remaining(left,view);
    }
    void accounts(boolean realtime,boolean extra){
        Sheet sh=new Sheet(extra?"다른 서비스":"계정 연결");
        for(int n:extra?new int[]{2,4,0}:new int[]{3,5,1}){
            TextView label=put(sh.body,txt("",15,FG,true),MATCH_PARENT,WRAP_CONTENT);
            LinearLayout bar=put(sh.body,row(),MATCH_PARENT,48);
            TextView test=put(bar,btn("테스트",14,MINT,SURF,10,()->testConnection(OnlineKey.open(prefs,()->isDestroyed(),Collections.emptyMap(),realtime,n))),0,44,1);
            TextView change=put(bar,btn("변경",14,FG,SURF,10,()->keyEditor(realtime,n,false,()->{})),0,44,1);
            TextView del=put(bar,btn("삭제",14,SUB,SURF,10,()->confirm(providers[n]+" 키 삭제","이 서비스의 저장 키만 삭제합니다.","삭제",()->OnlineKey.removeKey(prefs,n))),0,44,1);
            watchSheet(sh,()->{
                boolean has=OnlineKey.has(prefs,n);
                label.setText(providers[n]+(has?"  ✓ 키 저장됨":"  연결 전")+"  "+prefs.getString("test198."+n,""));
                test.setEnabled(has);del.setEnabled(has);change.setText(has?"변경":"연결하기");
            });
            sh.desc(n==3?"무료·유료 등급은 Google AI Studio에서 확인하세요.":n==1?usage198():serviceNote(n));
            if(OnlineTranslator.chat(n))assistSwitch(sh,n);
        }
        if(!extra)sh.option("유료 서비스 · GPT, Perplexity 등  ›",false,()->accounts(realtime,true));
        sh.show();
    }
    void budget(){
        LinearLayout body=col();pad(body,16,10,10);
        String[] keys={"dayWon","monthWon","fx198"},labels={"하루 한도(원)","한 달 한도(원)","환율(원/USD) · 기본 1,400원"};
        EditText[] inputs=new EditText[3];
        for(int i=0;i<3;i++){
            body.addView(txt(labels[i],13,SUB,false));EditText x=inputs[i]=new EditText(this);
            x.setInputType(InputType.TYPE_CLASS_NUMBER);x.setHint(i==2?"1400":"제한 없음");x.setText(prefs.getString(keys[i],""));body.addView(x);
        }
        body.addView(txt("추정치 기준 · 태평양 시간. 무료 할당과 단가 미설정분은 반영되지 않으며 실제 결제 한도와 다릅니다.",12,SUB,false));
        new AlertDialog.Builder(this).setTitle("Gemini 예산 상한 · 추정치").setView(body).setNegativeButton("취소",null)
            .setPositiveButton("저장",(d,n)->{
                android.content.SharedPreferences.Editor e=prefs.edit();
                for(int i=0;i<3;i++){
                    String v=inputs[i].getText().toString();
                    if(v.length()>10){toast("금액을 다시 확인하세요.");return;}
                    e.putString(keys[i],v);
                }e.apply();
            }).show();
    }
    void advanced198(int[] src,int[] dst,int[] model){
        Sheet sub=new Sheet("고급 설정");
        sub.desc("미리 준비 시간 · 일시정지 또는 충전 중에는 영상 끝까지 준비할 수 있어요. 온라인 사용량이 늘 수 있습니다.");
        int[] lead={Math.max(0,Math.min(2,prefs.getInt("ahead198",90)/30-1))};
        choices(put(sub.body,row(),MATCH_PARENT,46),new String[]{"30초","60초","90초"},lead,()->prefs.edit().putInt("ahead198",(lead[0]+1)*30).apply());
        int[] backup={prefs.getBoolean("protect199",false)?1:0};
        sub.desc("DeepL 크레딧 보호 · 자동과 음성까지 AI에 적용\n쓰지 않음을 고르면 Gemini가 늦거나 실패해도 DeepL 번역을 요청하지 않고 병행 AI나 기기로 번역합니다. 잔량 조회와 연결 테스트는 별도이며 빠르게 모드는 그대로 DeepL을 사용합니다.");
        choices(put(sub.body,row(),MATCH_PARENT,46),new String[]{"늦을 때만 DeepL","DeepL 쓰지 않음"},backup,()->prefs.edit().putBoolean("protect199",backup[0]==1).apply());
        sub.option("Gemini 실시간 모델",false,()->selectGemini(true));
        sub.option("Gemini 일괄 모델",false,()->selectGemini(false));
        sub.option("예산 상한 · 추정치",false,this::budget);
        sub.option("비용 단가",false,this::costSettings);
        sub.option("영어·중국어 대사 온라인 번역     "+(prefs.getBoolean("ok200.lang",false)?"켜짐":"꺼짐"),prefs.getBoolean("ok200.lang",false),()->{
            if(prefs.getBoolean("ok200.lang",false))prefs.edit().putBoolean("ok200.lang",false).apply();
            else{prefs.edit().remove("ok200.lang").apply();foreignConsent(true,"en","ko",()->{});}
        });
        sub.option("원문 함께 보기",dual,this::changeDual);
        sub.option("내 표현 사전",false,()->lexicon(null));
        sub.option("진단 기록 · 대사 제외",prefs.getBoolean("diag19",false),()->prefs.edit().putBoolean("diag19",!prefs.getBoolean("diag19",false)).apply());
        modelControls(sub,src,dst,model,false,true);
        sub.desc("전문가용 · 실시간 서비스와 병행 순서");
        onlineSwitch(sub,true);onlineActions(sub,true);sub.show();
    }
    // English and Chinese lines were never sent by 1.9.9, so the old consent does not cover them.
    void foreignConsent(boolean realtime,String from,String to,Runnable next){
        if("ja".equals(from)||!Lang.scene(from,to)||!OnlineKey.enabled(prefs,realtime)||prefs.contains("ok200.lang")){next.run();return;}
        Sheet s=new Sheet("영어·중국어도 온라인으로 번역할까요?");
        s.desc("영어와 중국어 대사, 앞뒤 문맥, 관련 용어와 말투를 지금 선택한 온라인 서비스에 보냅니다. 영상 화면·음성·파일명·URI는 보내지 않습니다. 서비스 요금이 발생할 수 있습니다. 고급 설정에서 언제든 끌 수 있습니다.");
        put(s.body,primary("동의하고 온라인 번역",()->{prefs.edit().putBoolean("ok200.lang",true).apply();s.dia.dismiss();next.run();}),MATCH_PARENT,51);
        gap(s.body,7);
        s.option("기기 번역만 사용",false,()->{prefs.edit().putBoolean("ok200.lang",false).apply();next.run();});
        s.show();
    }
    // Asked once. The mode never changes without the button.
    void explainFast(){
        if(!"fast".equals(prefs.getString("liveMode198",""))||!OnlineKey.enabled(prefs,true)||!OnlineKey.has(prefs,1)||!OnlineKey.has(prefs,3)||prefs.getBoolean("fast200",false))return;
        prefs.edit().putBoolean("fast200",true).apply();
        confirm("지금은 모든 대사를 DeepL로 번역합니다","'빠르게' 모드가 켜져 있어 DeepL 글자 수가 대사마다 줄어듭니다. '자동'으로 바꾸면 Gemini가 먼저 번역하고, 재생 직전까지 늦은 대사만 DeepL에 보냅니다. Gemini에는 대사, 문맥, 화자 추정값, 관련 용어와 말투를 전송합니다. 영상 화면·파일명·URI는 보내지 않습니다. 그대로 쓰려면 창을 닫으세요.","동의하고 자동으로 변경",
            ()->prefs.edit().putBoolean("ok198.auto.true",true).putString("liveMode198","auto").putBoolean("textLive198",true).putInt("liveService198",3)
                .putBoolean("dualText198",true).putBoolean("voice198",false).putInt("order198",1).apply());
    }
    void status198(){
        if(live==null)return;
        Sheet s=new Sheet("실시간 자막 상세");
        s.desc(usage198());
        s.desc("지금 상태 · "+(live.error199.isEmpty()?live.warning.isEmpty()?"오류 없음":live.warning.replaceFirst("^ · ",""):live.error199));
        s.desc("이번 재생에서 사용한 양\n"+(live.audioMode?"Gemini 음성 "+live.onlineCount+"구간":(OnlineKey.primary(prefs,true)<2?"Gemini":OnlineTranslator.NAMES[OnlineKey.primary(prefs,true)])+" 확정 "+live.gemLines+"줄 · 요청 "+live.requests+"회 · 재시도 "+live.retries+"회")
            +"\nDeepL 번역 "+live.deepCount+"줄 · "+live.deepChars+"자"+(live.deepCount>0?" (늦어서 "+live.lateLines+" · 오류·한도 "+live.errorLines+")":"")
            +(live.replaced>0?"\n이 중 "+live.replaced+"줄은 이후 AI 번역으로 바뀜":"")
            +(live.assistLines>0?"\n병행 AI ("+(OnlineKey.primary(prefs,true)==5?"Gemini":chain().replaceAll("^Gemini( → )?|(?:DeepL → )?기기$","").replaceAll(" → $",""))+") "+live.assistLines+"줄":"")
            +"\n저장된 번역 재사용 "+live.cacheLines+"줄 · 기기 "+(live.directCount+live.backupCount)+"줄 (ONNX "+live.directCount+", ML Kit "+live.backupCount+") · 원문 "+live.originalCount+"줄");
        if(!live.lastSwitch.isEmpty())s.desc("지난 대체 이유 · "+live.lastSwitch+(live.error199.isEmpty()?" (지금은 해결됨)":""));
        s.option("화면 안내 표시 · 위치",false,this::chipSettings);
        s.desc((live.audioMode?"Gemini 음성":liveModel==3?"SenseVoice":liveModel==1?"Small":liveModel==2?"Tiny":"Base")+" · "+live.phase);
        s.show();
    }
    void cards(Sheet sh,boolean realtime,int[] src,int[] dst,int[] model){
        String[] modes=realtime?new String[]{"auto","groq","fast","voice","offline"}:new String[]{"fast","balanced","best"};
        String[] labels=realtime?new String[]{"자동 · Gemini 먼저 (추천)","Groq 먼저 · 무료","빠르게 · DeepL","음성까지 AI","인터넷 없이"}:new String[]{"빠르게","균형 (추천)","최고 품질"};
        String key=realtime?"liveMode198":"batchMode198";
        for(int i=0;i<modes.length;i++){
            String m=modes[i],title=labels[i];
            boolean local=m.equals("offline"),fast=m.equals("fast"),voice=m.equals("voice"),best=m.equals("best"),groq=m.equals("groq");
            int provider=fast?1:groq?5:3;
            LinearLayout card=put(sh.body,col(),MATCH_PARENT,WRAP_CONTENT);pad(card,14,10,10);
            TextView heading=put(card,one("",16,FG,true),MATCH_PARENT,26);
            TextView note=put(card,txt("",13,SUB,false),MATCH_PARENT,WRAP_CONTENT);
            gap(sh.body,7);
            card.setOnClickListener(v->{
                if(!local&&!OnlineKey.has(prefs,provider)){
                    confirm(providers[provider]+" 키 연결이 필요해요","계정 연결에서 키를 저장하고 이 카드를 선택하세요.","연결하기",()->keyEditor(realtime,provider,false,()->{}));return;
                }
                boolean paired=!local&&!fast&&!groq&&OnlineKey.has(prefs,1),back=groq&&OnlineKey.has(prefs,3);
                String consent="ok198."+m+"."+(groq?back:paired);
                Runnable apply=()->{
                    android.content.SharedPreferences.Editor e=prefs.edit().putBoolean(consent,true).putString(key,m)
                        .putBoolean(realtime?"textLive198":"job198",!local).putInt(realtime?"liveService198":"batchService198",provider)
                        .putBoolean(realtime?"dualText198":"dualJob198",paired);
                    if(groq)e.putBoolean("back201",back);
                    if(realtime)e.putBoolean("voice198",voice).putInt("order198",fast?0:1);
                    if(!local&&(voice||!Lang.scene(CODES[src[0]],CODES[dst[0]]))){src[0]=3;dst[0]=1;}
                    if(best)model[0]=model[0]==3?3:1;
                    e.apply();
                };
                if(local||prefs.getBoolean(consent,false))apply.run();
                else confirm(title+" 사용 동의",(voice?"Gemini가 발화 구간의 음성을 직접 듣습니다. ":best?"인식이 모호한 구간의 음성을 Gemini에 보내 재확인할 수 있습니다. ":"")+
                    (fast?"DeepL에 인식문과 문맥을 전송합니다.":(groq?"Groq":"Gemini")+"에 대사, 문맥, 화자 추정값, 관련 용어와 말투를 전송합니다.")+(back?" Groq가 늦거나 한도에 걸린 장면은 같은 내용을 Gemini에 보냅니다.":"")+
                    (paired?" 지연·한도 또는 오류 시 DeepL에 대상 문장과 문맥을 전송합니다.":"")+" 영상 화면·파일명·URI는 보내지 않습니다. 서비스 요금이 발생할 수 있습니다.","동의하고 선택",apply);
            });
            watchSheet(sh,()->{
                boolean active=m.equals(prefs.getString(key,"")),ready=local||OnlineKey.has(prefs,provider);
                card.setAlpha(ready?1f:0.55f);card.setBackground(box(active?0xff164741:SURF,14));heading.setText((active?"●  ":"○  ")+title);
                heading.setTextColor(active?MINT:FG);
                note.setText(local?"기기에서만 번역 · 무료\n속도 ●●●   품질 ●○○":
                    fast?"모든 대사를 DeepL로 번역 · 1시간 약 1.2만 자 차감\n속도 ●●●   품질 ●●○":
                    groq?"Groq가 먼저 번역하고 늦거나 한도에 걸리면 "+(OnlineKey.has(prefs,3)?"Gemini가":"기기 번역이")+" 대신해요 · DeepL 사용 안 함\n무료 하루 100회 · 60분 영상 한 편을 다 채우지 못할 수 있어요":
                    voice?"인식이 어려울 때 Gemini가 직접 듣기 · 데이터 사용 많음\n속도 ●●○   품질 ●●●":
                    best?"Small / Kotoba + Gemini 장면 번역 · 모호한 구간 음성 확인":
                    realtime?"먼저 번역하고 늦으면 다음 순서로 · "+chain()+"\n속도 ●●●   품질 ●●●":"기기 인식 + Gemini 장면 번역 · 60분 약 90~150회");
            });
            if(realtime&&m.equals("auto")){groqRow(sh);gap(sh.body,7);}
        }
        TextView usage=put(sh.body,txt("",13,MINT,false),MATCH_PARENT,WRAP_CONTENT);watchSheet(sh,()->usage.setText(usage198()));
        LinearLayout buttons=put(sh.body,row(),MATCH_PARENT,50);
        put(buttons,btn("계정 연결  ›",14,FG,SURF,12,()->accounts(realtime,false)),0,45,1);
        put(buttons,btn("고급 설정  ›",14,FG,SURF,12,()->{
            if(realtime)advanced198(src,dst,model);
            else{Sheet s=new Sheet("기기 번역과 온라인 설정");enginePicker(s,false);s.option("예산 상한 · 추정치",false,this::budget);s.show();}
        }),0,45,1);
        styleControls(sh);
    }
    void chooseLive(){
        Sheet sh=new Sheet("실시간 자막 설정");
        sh.desc("재생하면서 바로 보고, 다음에 같은 영상에서 다시 사용합니다.");
        boolean oldOnline=OnlineKey.enabled(prefs,true);
        String oldSecret=OnlineKey.revision(prefs);
        int oldStyle=prefs.getInt("talk18",0);

        boolean previousDirect=prefs.getBoolean("direct15",true);
        int[] src={liveLang},dst={liveTarget},quality={liveModel};
        boolean oldVoice=prefs.getBoolean("voice198",false);
        sh.option("화면 안내 표시 · 위치",false,this::chipSettings);
        if(live!=null)sh.option("번역 사용 내역 · 대체 이유",false,this::status198);
        sh.desc("영상 음성 · 한국어로 번역합니다. 일본어가 기본이며 음성까지 AI는 일본어에서만 동작합니다.");
        int[] codes={3,2,4,0},pick={0};
        LinearLayout speech=put(sh.body,row(),MATCH_PARENT,46);
        choices(speech,new String[]{"일본어","영어","중국어","자동 감지"},pick,()->{
            src[0]=codes[pick[0]];dst[0]=1;if(src[0]!=3&&quality[0]==3)quality[0]=0;
        });
        // The advanced sheet edits the same values and also offers other languages.
        watchSheet(sh,()->{int n=-1;for(int i=0;i<4;i++)if(codes[i]==src[0]&&dst[0]==1)n=i;paintChoices(speech,n);});
        cards(sh,true,src,dst,quality);
        int[] sync={waitSync?0:1};
        choices(put(sh.body,row(),MATCH_PARENT,46),new String[]{"자막 맞춰 재생","바로 재생"},sync,()->{});
        sh.desc("자막 맞춰 재생 · 자막이 준비될 때까지 잠깐 기다렸다가 함께 재생합니다.\n바로 재생 · 영상을 먼저 재생하고 자막은 준비되는 대로 띄웁니다.");
        put(sh.body,primary("설정 적용",()->{
            sh.dia.dismiss();
            boolean restart=oldVoice!=prefs.getBoolean("voice198",false)||oldOnline!=OnlineKey.enabled(prefs,true)||oldStyle!=prefs.getInt("talk18",0)||!oldSecret.equals(OnlineKey.revision(prefs))||previousDirect!=prefs.getBoolean("direct15",true)||src[0]!=liveLang||dst[0]!=liveTarget||quality[0]!=liveModel;
            liveLang=src[0];liveTarget=dst[0];liveModel=quality[0];waitSync=sync[0]==0;if(!waitSync)releaseWait();
            prefs.edit().putInt("liveLang",liveLang).putInt("liveTarget",liveTarget).putBoolean("sync",waitSync).putInt("live192",liveModel).apply();
            if(restart&&live!=null)restartLive();else liveUI();
            foreignConsent(true,CODES[src[0]],CODES[dst[0]],()->{});
        }),MATCH_PARENT,50);
        sh.show();
    }
    void requestPack(boolean mobile){
        if(PackJob.metered(this))confirm("일한 번역 모델",downloadWarning("약 321MB"),"계속 받기",this::beginPack);
        else beginPack();
    }
    void beginPack(){
        boolean mobile=true;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&!prefs.getBoolean("packAsked",false)){
            prefs.edit().putBoolean("packAsked",true).apply();packMobile=mobile;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},84);
        }else PackJob.schedule(this,true,mobile);
    }
    void clearOnnx(){
        Work w=CaptionService.current;
        if(live!=null&&!live.done||w!=null&&!w.done){toast("자막 작업을 마치고 다시 시도하세요.");return;}
        JaKoOnnxTranslator.trim();toast("메모리 캐시 해제 요청 · 설치 파일 유지");
    }
    void languageControls(Sheet sh,int[] src,int[] dst,int[] model){
        modelControls(sh,src,dst,model,false);
    }
    void modelControls(Sheet sh,int[] src,int[] dst,int[] model,boolean packOnly){
        modelControls(sh,src,dst,model,packOnly,false);
    }
    void modelControls(Sheet sh,int[] src,int[] dst,int[] model,boolean packOnly,boolean realtime){
        String[] heads={"원어 음성","자막 언어","인식 모델"};
        String[][] labels={LANG,OUTPUT,{"기본 · Base",SmallModel.SMALL.ready(this)?"고정확도 · Small":"Small (190MB)",SmallModel.TINY.ready(this)?"속도 우선 · Tiny":"속도 우선 · Tiny (32MB)",SmallModel.KOTOBA.ready(this)?"일본어 특화 · Kotoba":"일본어 특화 · Kotoba(538MB)"}};
        if(!realtime){
            labels[2]=Arrays.copyOf(labels[2],5);labels[2][4]="일본어 초고속 · SenseVoice";
            if(model[0]==4&&src[0]!=3)model[0]=0;
        }
        if(realtime)labels[2][3]="일본어 · SenseVoice INT8"+(SenseVoice.ready(SenseVoice.dir(getNoBackupFilesDir()))?"":" (240MB)");
        int[][] vals={src,dst,model};
        TextView[] fields=new TextView[3];
        LinearLayout translation=col();
        CheckBox direct=new CheckBox(this);
        direct.setText("기기 내 빠른 일본어 번역 사용");direct.setTextColor(MINT);
        direct.setChecked(prefs.getBoolean("direct15",true));
        put(translation,direct,MATCH_PARENT,WRAP_CONTENT);
        TextView note=txt("전용 모델은 약 321MB입니다. 자동 받기는 요금이 부과되지 않는 네트워크에서 시작합니다. Wi-Fi와 여유 공간 650MB를 권장합니다. 받는 중이거나 오류가 나면 ML Kit(최초 약 89MB)을 사용합니다. 체크를 해제하면 사전 처리 후 ML Kit을 사용합니다. 모델 출처와 조건은 도움말의 오픈소스 라이선스에서 확인하세요.",13,SUB,false);
        pad(note,4,6,10);put(translation,note,MATCH_PARENT,WRAP_CONTENT);
        File dir=JaKoPack.directory(getNoBackupFilesDir());
        TextView pack=btn("",14,MINT,SURF,12,()->{});
        put(translation,pack,MATCH_PARENT,46);
        TextView mobile=put(translation,btn("이번만 모바일 데이터 허용",14,MINT,SURF,12,()->requestPack(true)),MATCH_PARENT,46);
        TextView clear=put(translation,btn("ONNX 메모리 캐시 비우기",14,SUB,SURF,12,this::clearOnnx),MATCH_PARENT,46);
        Runnable state=()->{
            mobile.setVisibility(direct.isChecked()&&PackJob.canAllow(this)?View.VISIBLE:View.GONE);
            clear.setVisibility(direct.isChecked()?View.GONE:View.VISIBLE);
            boolean ready=JaKoPack.ready(dir);
            pack.setEnabled(!ready);
            pack.setText(ready?"일한 전용 모델 설치됨":PackJob.waiting(this)?(JaKoPack.progress.isEmpty()?"Wi-Fi 대기 중":JaKoPack.progress)+" · 중지":
                JaKoPack.progress.isEmpty()?"지금 받기 · 약 321MB":JaKoPack.progress+" · 다시 받기");
            pack.setVisibility(direct.isChecked()?View.VISIBLE:View.GONE);
        };
        direct.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean("direct15",on).apply();
            if(!on)PackJob.pause(this);
            else if(JaKoPack.ready(dir)){if(!"llm".equals(prefs.getString("engine18","onnx")))JaKoOnnxTranslator.preload(dir);}
            else prefs.edit().putBoolean("packPaused",false).apply();
            state.run();
        });
        pack.setOnClickListener(v->{
            if(PackJob.waiting(this))PackJob.pause(this);
            else requestPack(true);
            state.run();
        });
        pack.post(new Runnable(){public void run(){
            if(!sh.dia.isShowing())return;
            state.run();pack.postDelayed(this,500);
        }});
        if(packOnly){put(sh.body,translation,MATCH_PARENT,WRAP_CONTENT);state.run();sh.desc(JaKoOnnxTranslator.diagnostics()+"\n"+LlamaTranslator.diagnostics());return;}
        TextView recommend=btn("",14,MINT,CARD,12,()->{});
        Runnable paint=()->{
            boolean pair="ja".equals(CODES[src[0]])&&"ko".equals(CODES[dst[0]]);
            translation.setVisibility(pair||src[0]==0&&dst[0]==1?View.VISIBLE:View.GONE);
            state.run();
            if(translation.getVisibility()==View.VISIBLE&&direct.isChecked()&&JaKoPack.ready(dir))
                {if(!"llm".equals(prefs.getString("engine18","onnx")))JaKoOnnxTranslator.preload(dir);}
            recommend.setVisibility(pair?View.VISIBLE:View.GONE);
            recommend.setText(model[0]==1?"일본어 → 한국어  ·  Small 선택됨":"일본어 → 한국어  ·  권장 모델 Small 선택");
            recommend.setEnabled(model[0]!=1);
        };
        for(int j=0;j<3;j++){
            final int i=j;
            TextView v=btn(heads[i]+"     "+labels[i][vals[i][0]]+"  ▾",15,LIT,SURF,12,()->{});
            fields[i]=v;
            v.setOnClickListener(view->options(heads[i],i==2&&src[0]!=3?Arrays.copyOf(labels[i],!realtime&&src[0]==0?4:3):labels[i],vals[i][0],x->{
                vals[i][0]=x;if(src[0]!=3&&(model[0]==4||(realtime||src[0]!=0)&&model[0]==3)){model[0]=0;fields[2].setText(heads[2]+"     "+labels[2][0]+"  ▾");}v.setText(heads[i]+"     "+labels[i][x]+"  ▾");paint.run();
            }));
            v.setGravity(CENTER_VERTICAL);pad(v,14,0,0);put(sh.body,v,MATCH_PARENT,49);gap(sh.body,7);
        }
        recommend.setOnClickListener(view->{
            model[0]=1;fields[2].setText(heads[2]+"     "+labels[2][1]+"  ▾");paint.run();
        });
        put(sh.body,recommend,MATCH_PARENT,48);
        TextView folded=put(sh.body,one("온라인 연결 실패 시 기기 번역으로 전환",13,SUB,false),MATCH_PARENT,38);
        put(sh.body,translation,MATCH_PARENT,WRAP_CONTENT);paint.run();
        watchSheet(sh,()->{
            boolean pair=(src[0]==3||src[0]==0)&&dst[0]==1;
            boolean net=OnlineKey.enabled(prefs,realtime);
            folded.setVisibility(pair&&net?View.VISIBLE:View.GONE);
            translation.setVisibility(pair&&!net?View.VISIBLE:View.GONE);
            if(direct.isChecked()!=prefs.getBoolean("direct15",true))direct.setChecked(!direct.isChecked());
        });
        sh.desc("일본어 음성은 원어를 일본어로 지정하고 Small(약 190MB)을 권장합니다. Small은 음성 인식용이며 처리 시간이 길어질 수 있습니다. 자동 감지는 구간마다 언어를 확인합니다. 번역 언어팩은 별도입니다.");
    }
    void toggleLive(){
        if(player==null)return;
        if(live!=null){
            live.stop();live=null;
            cues=priorLines;priorLines=null;delay=priorDelay;showSubs=priorShow;
            if(loaded)player.setSpuTrack(priorTrack);
            releaseWait();liveUI();refreshRows();info("실시간 자막 끄기");return;
        }
        Work w=CaptionService.current;
        if(awaiting||(w!=null&&!w.done)){toast("진행 중인 AI 자막 생성을 먼저 중지해 주세요.");liveUI();return;}
        if(atEnd){requestOpen(data.uri,data.title,engine,triedFallback,0,liveLang);return;}
        priorLines=cues;priorDelay=delay;priorShow=showSubs;
        priorTrack=loaded?player.getSpuTrack():-1;
        delay=0;
        restartLive();explainFast();foreignConsent(true,CODES[liveLang],CODES[liveTarget],()->{});
    }
    void restartLive(){
        Live previous=live;
        if(previous!=null)previous.retire();
        live=new Live(position);reported=0;
        showSubs=true;
        int index=0;
        if(loaded){
            player.setSpuTrack(-1);
            Playback.Track[] tracks=player.getAudioTracks();
            int n=0;
            if(tracks!=null)for(Playback.Track t:tracks)if(t.id>=0){
                if(player.getAudioTrack()==t.id)index=n;
                n++;
            }
        }
        if(waitSync&&ready&&player.isPlaying()){waiting=true;player.pause();}
        gate.reset();gate.begin(SystemClock.uptimeMillis());liveRevision=revision();
        liveUI();refreshRows();info(waiting?"자막 준비 중 · ▶ 영상 먼저 보기":LANG[liveLang]+" 자막 준비 중");
        final Live job=live;
        final int track=index;job.track=index;job.length=duration;
        job.lang=CODES[liveLang];
        if(previous==null||previous.track!=track||!previous.pair||!previous.lang.equals(job.lang))cues=new ArrayList<>();
        job.pair=Lang.scene(CODES[liveLang],CODES[liveTarget]);
        if(!job.pair)cues=new ArrayList<>();
        Runnable start=()->{if(live==job&&!job.canceled)job.start(getApplicationContext(),data.uri,CODES[liveLang],CODES[liveTarget],liveModel,track,this);};
        int download=liveModel==3?4:liveModel;
        if(!Live.audioEnabled(prefs,CODES[liveLang],CODES[liveTarget])&&!installed(download)&&PackJob.metered(this)){
            Runnable cancel=()->{if(live==job)toggleLive();};
            new AlertDialog.Builder(this).setTitle("실시간 음성 모델").setMessage(downloadWarning(modelSize(download)))
                .setPositiveButton("계속 받기",(d,n)->start.run()).setNegativeButton("취소",(d,n)->cancel.run())
                .setOnCancelListener(d->cancel.run()).show();
        }else start.run();
    }
    void releaseWait(){
        if(waiting&&resumed){waiting=false;if(ready&&!atEnd&&!player.isPlaying())startPlayback();}
    }
    final SyncGate gate=new SyncGate();
    // The only place that pauses for, or resumes after, missing Korean.
    void pace(String note){
        if(live==null||live.done){releaseWait();return;}
        long now=SystemClock.uptimeMillis();
        if(waiting){
            if(!gate.release(false,position,live.until,duration,SPEEDS[speed],now))return;
            releaseWait();liveUI();
            if(gate.timedOut)info("자막 준비가 늦어 영상을 먼저 재생합니다");
        }else if(ready&&!atEnd&&gate.hold(waitSync,false,false,player.isPlaying(),position,live.until,duration,now)){
            waiting=true;player.pause();liveUI();if(!note.isEmpty())info(note);
        }
    }
    String liveRevision="";
    String revision(){return OnlineKey.enabled(prefs,true)+OnlineKey.revision(prefs)+prefs.getBoolean("voice198",false)+prefs.getBoolean("ok200.lang",false);}
    // A changed service or a withdrawn consent stops the open client at once. Without a restart the card
    // would say one thing while the session silently went on with the device model.
    void settingsChanged(){
        if(live==null||live.done||sheets>0||liveRevision.equals(revision()))return;
        restartLive();info("바뀐 번역 설정으로 다시 준비합니다");
    }
    public void publish(Live job,ArrayList<Cue> lines,long until){
        if(job!=live)return;
        job.drafts.removeIf(c->c.b<=until);job.until=Math.max(job.until,until);job.heard=Math.max(job.heard,job.until);SubtitleTimeline.merge(cues,lines);if(job.originalCount>0&&reported==0){reported=job.originalCount;toast("일부 자막은 번역하지 못해 원문을 표시합니다.");}
        if(waiting)pace("");liveUI();refreshRows();
    }
    public void complete(Live job,int rc){
        if(job!=live)return;
        if(rc!=0){job.done=true;job.failed=true;releaseWait();liveUI();refreshRows();toast(rc==9?"번역 실패 · 원어 지정과 언어팩 연결을 확인하세요.":rc==10?"모델 다운로드 실패 · 공간과 연결을 확인하거나 Base를 선택하세요.":rc==3?"음성 트랙을 찾을 수 없습니다.":"이 구간의 음성을 인식할 수 없습니다.");return;}
        job.done=true;releaseWait();liveUI();refreshRows();
    }
}
