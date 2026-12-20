package kr.moa.cine;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import static kr.moa.cine.CaptionTranslator.*;

// One worker owns every native handle. A late session creation cannot race a close or seek.
final class JaKoOnnxTranslator implements TextTranslator {
    final File dir;
    final Status status;
    final Cancel cancel;
    final boolean live,autoDownload;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"JaKo-cache");t.setDaemon(true);return t;
    });
    private static String cached;
    // One cache per verified model in this process. The worker is its sole owner.
    private static final LinkedHashMap<String,String> translations=new LinkedHashMap<String,String>(256,0.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,String> e){return size()>384;}
    };
    static volatile int hits;
    static volatile int loads;
    static volatile long verifyMs=-1,loadMs=-1,inferMs=-1;
    static String ms(long t){return t<0?"미측정":t+" ms";}
    volatile String lastReason="not_ready";
    static volatile int lowConfidence,kana,lengthRatio,unchanged,empty,tooLong;
    static volatile int timeouts,loadTimeouts,noEos,repeated,special,exceptions;
    public String reason(){return lastReason;}
    private static synchronized void count(String s){
        switch(s){
            case "low_confidence":lowConfidence++;break;
            case "kana":kana++;break;
            case "length_ratio":lengthRatio++;break;
            case "unchanged":unchanged++;break;
            case "empty":empty++;break;
            case "too_long":tooLong++;break;
            case "timeout":timeouts++;break;case "load_timeout":loadTimeouts++;break;case "no_eos":noEos++;break;case "repeated":repeated++;break;case "special_token":special++;break;default:if(s.startsWith("exception:"))exceptions++;}
    }
    static String diagnostics(){
        return "ONNX 최근 측정값\n검증 "+ms(verifyMs)+" · 로드 "+ms(loadMs)+" ("+loads+"회)\n문장 추론 "+ms(inferMs)+" · 큐 대기 제외\n이전 번역 재사용 "+hits+"회\n폴백 사유 · 타임아웃 "+timeouts+" · EOS없음 "+noEos+" · 반복 "+repeated+" · 특수토큰 "+special+" · 로드대기 "+loadTimeouts+" · 예외 "+exceptions+"\n게이트 · 저신뢰 "+lowConfidence+" · 가나 "+kana+" · 길이비 "+lengthRatio+" · 원문동일 "+unchanged+" · 빈출력 "+empty+" · 길이초과 "+tooLong;
    }
    long inferenceLimit,loadLimit;
    Runnable download;
    static Future<Boolean> preload(File dir){
        return worker.submit(()->{load(dir);return true;});
    }
    static void trim(){worker.execute(JaKoOnnxTranslator::evict);}
    private static void evict(){
        translations.clear();
        release(decoder);release(encoder);release(tokens);release(env);
        decoder=encoder=null;tokens=null;env=null;cached=null;
    }
    private static OrtEnvironment env;
    private static OrtSession encoder,decoder;
    private static JaKoTokens tokens;
    private volatile boolean closed;
    private OrtSession.RunOptions current;
    private boolean requested,initialized;
    private long setup;
    long lastMillis;
    JaKoOnnxTranslator(File dir,Status status,Cancel cancel,boolean live,boolean autoDownload){
        inferenceLimit=live?2500:10000;loadLimit=live?1500:15000;this.dir=dir;this.status=status;this.cancel=cancel;this.live=live;this.autoDownload=autoDownload;
    }
    public long setupMillis(){return setup;}
    private synchronized void abort(){
        if(current!=null)try{current.setTerminate(true);}catch(Exception ignored){}
    }
    private boolean stopped(){return closed||cancel.stopped()||Thread.currentThread().isInterrupted();}
    private Future<Boolean> loading;
    void warm(){
        if(loading==null&&!requested&&autoDownload&&!JaKoPack.ready(dir)){
            requested=true;if(download!=null)download.run();
        }
        if(!closed&&loading==null&&JaKoPack.ready(dir)){
            loading=preload(dir);
        }
    }
    private <T>T bounded(Future<T> f,long ms)throws Exception{
        long until=System.nanoTime()+ms*1000000L;
        try{
            while(!stopped()){
                long left=until-System.nanoTime();
                if(left<=0)throw new TimeoutException();
                try{return f.get(Math.min(left,40000000L),TimeUnit.NANOSECONDS);}
                catch(TimeoutException tick){}
            }
            throw new InterruptedException();
        }finally{if(f!=loading&&!f.isDone()){f.cancel(true);abort();}}
    }
    public String translate(String lang,String text)throws Exception{
        lastReason="not_ready";
        try{
            String v=runSentence(lang,text);
            if(stopped())lastReason="canceled";
            else if(v!=null&&!"cache".equals(lastReason))lastReason="ok";
            return v;
        }catch(Exception|LinkageError|OutOfMemoryError e){
            Throwable t=e instanceof ExecutionException?e.getCause():e;
            String m=String.valueOf(t.getMessage());
            lastReason=stopped()||t instanceof InterruptedException?"canceled":t instanceof TimeoutException?(initialized?"timeout":"load_timeout"):
                m.equals("special")?"special_token":m.matches("tokens|words|input")?"too_long":"exception:"+t.getClass().getSimpleName();
            return null;
        }finally{count(lastReason);}
    }
    private String runSentence(String lang,String text)throws Exception{
        if(!"ja".equals(lang)||stopped())return null;
        warm();
        if(loading==null||!JaKoPack.ready(dir)){
            status.set("ML Kit 사용");
            return null;
        }
        if(!initialized){
            long start=System.nanoTime();
            status.set("일한 ONNX 준비 중");
            try{
                bounded(loading,loadLimit);
                initialized=true;
            }catch(ExecutionException e){loading=null;throw e;}
            finally{setup+=(System.nanoTime()-start)/1000000;}
        }
        status.set("일한 ONNX 번역 중");
        long start=System.nanoTime();
        try{return bounded(worker.submit(()->{load(dir);
            JaKoPack.check(this::stopped);
            String value=translations.get(text);
            if(value!=null){hits++;lastReason="cache";return value;}
            long t0=System.nanoTime();
            try{value=infer(text,t0+inferenceLimit*1000000L);}
            finally{inferMs=(System.nanoTime()-t0)/1000000;}
            if(value!=null&&!stopped())translations.put(text,value);
            return value;}),inferenceLimit+(live?2000:30000));}
        finally{lastMillis=(System.nanoTime()-start)/1000000;}
    }
    // Only the cache worker touches shared handles. Loading outlives the requesting player.
    private static void load(File dir)throws Exception{
        if(!JaKoPack.ready(dir))throw new IOException("missing");
        String key=dir.getAbsolutePath()+JaKoPack.signature(dir);
        if(key.equals(cached))return;
        evict();
        long started=System.nanoTime();
        JaKoPack.verify(dir,()->false);
        verifyMs=(System.nanoTime()-started)/1000000;
        started=System.nanoTime();
        try{
        tokens=new JaKoTokens(dir);
        env=OrtEnvironment.getEnvironment();
        try(OrtSession.SessionOptions o=new OrtSession.SessionOptions()){
            int cores=Runtime.getRuntime().availableProcessors();
            o.setIntraOpNumThreads(Math.max(1,Math.min(2,cores/2)));
            o.setInterOpNumThreads(1);
            o.addConfigEntry("session.intra_op.allow_spinning","0");
            o.setCPUArenaAllocator(false);
            encoder=env.createSession(new File(dir,"encoder.onnx").getPath(),o);
            
            decoder=env.createSession(new File(dir,"decoder.onnx").getPath(),o);
        }
        cached=key;loads++;loadMs=(System.nanoTime()-started)/1000000;
        }finally{if(cached==null)evict();}
    }
    private String infer(String text,long deadline)throws Exception{
        long[] ids=tokens.encode(text),mask=new long[ids.length];Arrays.fill(mask,1);
        try(OrtSession.RunOptions run=new OrtSession.RunOptions()){
            synchronized(this){current=run;}
            try{
                JaKoPack.check(this::stopped);
                try(OnnxTensor x=OnnxTensor.createTensor(env,new long[][]{ids});
                    OnnxTensor m=OnnxTensor.createTensor(env,new long[][]{mask})){
                    Map<String,OnnxTensor> in=new HashMap<>();in.put("input_ids",x);in.put("attention_mask",m);
                    try(OrtSession.Result out=encoder.run(in,run)){
                        return decode((OnnxTensor)out.get("last_hidden_state").get(),run,Math.min(256,ids.length*3+20),text,ids.length,deadline);
                    }
                }
            }finally{synchronized(this){current=null;}}
        }
    }
    private String decode(OnnxTensor hidden,OrtSession.RunOptions run,int limit,String source,int length,long deadline)throws Exception{
        DecodePolicy policy=new DecodePolicy();
        StringBuilder result=new StringBuilder();
        Map<String,OnnxTensor> inputs=new HashMap<>();inputs.put("encoder_hidden_states",hidden);
        // Exported decoder_start_token_id and EOS are both 1. The first branch ignores dummy KV.
        int token=1;
        OrtSession.Result past=null;
        try(OnnxTensor dummy=OnnxTensor.createTensor(env,FloatBuffer.allocate(12*64),new long[]{1,12,1,64});
            OnnxTensor first=OnnxTensor.createTensor(env,new boolean[]{false});
            OnnxTensor cached=OnnxTensor.createTensor(env,new boolean[]{true})){
            for(int step=0;step<limit;step++){
                JaKoPack.check(this::stopped);
                if(System.nanoTime()>deadline)throw new TimeoutException();
                inputs.put("use_cache_branch",past==null?first:cached);
                for(int i=0;i<24;i++){
                    String suffix=(i/2)+(i%2==0?".key":".value");
                    inputs.put("past_key_values."+suffix,past==null?dummy:(OnnxTensor)past.get("present."+suffix).get());
                }
                try(OnnxTensor id=OnnxTensor.createTensor(env,new long[][]{{token}})){
                    inputs.put("input_ids",id);
                    OrtSession.Result next=decoder.run(inputs,run);
                    if(past!=null)past.close();
                    past=next;
                }
                FloatBuffer logits=((OnnxTensor)past.get("logits").get()).getFloatBuffer();
                if(System.nanoTime()>deadline)throw new TimeoutException();
                token=policy.pick(logits,step,length);
                if(token<0){lastReason="special_token";return null;}
                if(token==1){
                    String s=result.toString().trim();
                    lastReason=DecodePolicy.check(source,s,policy.sum/(step+1));
                    return "ok".equals(lastReason)?s:null;
                }
                result.append(tokens.piece(token));
            }
            lastReason="no_eos";return null; // Never publish a truncated sequence without EOS.
        }finally{if(past!=null)past.close();}
    }
    private static void release(AutoCloseable item){
        if(item!=null)try{item.close();}catch(Exception|LinkageError ignored){}
    }
    public synchronized void close(){
        if(closed)return;
        closed=true;abort();
    }
}
