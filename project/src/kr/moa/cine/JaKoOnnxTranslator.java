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
    static String diagnostics(){
        return "ONNX 최근 측정값\n검증 "+ms(verifyMs)+" · 로드 "+ms(loadMs)+" ("+loads+"회)\n문장 추론 "+ms(inferMs)+" · 대기 포함\n이전 번역 재사용 "+hits+"회";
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
        inferenceLimit=live?1500:8000;loadLimit=live?350:15000;this.dir=dir;this.status=status;this.cancel=cancel;this.live=live;this.autoDownload=autoDownload;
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
            if(value!=null){hits++;return value;}
            value=infer(text);
            if(value!=null&&!stopped())translations.put(text,value);
            return value;}),inferenceLimit);}
        finally{inferMs=lastMillis=(System.nanoTime()-start)/1000000;}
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
    private String infer(String text)throws Exception{
        long[] ids=tokens.encode(Japanese.translationInput(text)),mask=new long[ids.length];Arrays.fill(mask,1);
        try(OrtSession.RunOptions run=new OrtSession.RunOptions()){
            synchronized(this){current=run;}
            try{
                JaKoPack.check(this::stopped);
                try(OnnxTensor x=OnnxTensor.createTensor(env,new long[][]{ids});
                    OnnxTensor m=OnnxTensor.createTensor(env,new long[][]{mask})){
                    Map<String,OnnxTensor> in=new HashMap<>();in.put("input_ids",x);in.put("attention_mask",m);
                    try(OrtSession.Result out=encoder.run(in,run)){
                        return decode((OnnxTensor)out.get("last_hidden_state").get(),run,Math.min(256,ids.length*3+20));
                    }
                }
            }finally{synchronized(this){current=null;}}
        }
    }
    private String decode(OnnxTensor hidden,OrtSession.RunOptions run,int limit)throws Exception{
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
                float best=Float.NEGATIVE_INFINITY;token=-1;
                for(int i=0;i<51200;i++){
                    float score=logits.get(i);
                    if(score>best){best=score;token=i;}
                }
                if(token<0)return null;
                if(token==1){
                    String s=result.toString().trim();
                    return s.isEmpty()||s.matches("(?s).*(.{3,24})\\1{3,}.*")?null:s;
                }
                result.append(tokens.piece(token));
            }
            return null; // Never publish a truncated sequence without EOS.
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
